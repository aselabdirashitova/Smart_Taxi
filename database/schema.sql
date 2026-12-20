--
-- PostgreSQL database dump
--

\restrict wTK77XVbG1i9MH4GK23R5gznicUgksdf2n2dZkQ7LoBHpH6p8agPB51aI4cVWSe

-- Dumped from database version 14.23 (Homebrew)
-- Dumped by pg_dump version 14.23 (Homebrew)

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: fn_complaints_before(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_complaints_before() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE t_driver BIGINT; o_passenger BIGINT;
BEGIN
    SELECT t.driver_id, o.passenger_id INTO t_driver, o_passenger
      FROM trips t JOIN orders o ON o.id = t.order_id WHERE t.id = NEW.trip_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Поездка % не найдена', NEW.trip_id USING ERRCODE = '23514';
    END IF;
    IF NEW.passenger_id <> o_passenger OR NEW.driver_id <> t_driver THEN
        RAISE EXCEPTION 'Пассажир или водитель в жалобе не совпадают с поездкой' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;


--
-- Name: fn_ctx_reason(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_ctx_reason() RETURNS character varying
    LANGUAGE sql STABLE
    AS $$
    SELECT NULLIF(current_setting('smarttaxi.reason', true), '')::VARCHAR(255);
$$;


--
-- Name: fn_ctx_user(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_ctx_user() RETURNS bigint
    LANGUAGE sql STABLE
    AS $$
    SELECT NULLIF(current_setting('smarttaxi.user_id', true), '')::BIGINT;
$$;


--
-- Name: fn_dispatch_runs_after(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_dispatch_runs_after() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF NEW.status = 'DRIVER_SELECTED' AND (TG_OP = 'INSERT' OR OLD.status <> 'DRIVER_SELECTED') THEN
        -- Водителю предложен заказ: он резервируется (OFFERED), но BUSY станет только после принятия.
        -- Условный UPDATE блокирует строку водителя: два заказа не получат одного водителя.
        UPDATE driver_profiles SET status = 'OFFERED' WHERE id = NEW.selected_driver_id AND status = 'AVAILABLE';
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Водитель % недоступен для назначения', NEW.selected_driver_id USING ERRCODE = '23514';
        END IF;
    ELSIF TG_OP = 'UPDATE' AND OLD.status = 'DRIVER_SELECTED' AND NEW.status <> 'DRIVER_SELECTED' THEN
        PERFORM fn_release_driver(NEW.selected_driver_id);
    END IF;
    RETURN NULL;
END;
$$;


--
-- Name: fn_driver_profiles_before(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_driver_profiles_before() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF TG_OP = 'INSERT' OR NEW.user_id IS DISTINCT FROM OLD.user_id THEN
        IF NOT EXISTS (SELECT 1 FROM users WHERE id = NEW.user_id AND role = 'DRIVER') THEN
            RAISE EXCEPTION 'Пользователь % не имеет роли DRIVER', NEW.user_id USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;


--
-- Name: fn_driver_status_log(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_driver_status_log() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        INSERT INTO driver_status_history (driver_id, old_status, new_status, change_reason, changed_by_user_id)
        VALUES (NEW.id, NULL, NEW.status, COALESCE(fn_ctx_reason(), 'Создание профиля'), fn_ctx_user());
    ELSE
        INSERT INTO driver_status_history (driver_id, old_status, new_status, change_reason, changed_by_user_id)
        VALUES (NEW.id, OLD.status, NEW.status, fn_ctx_reason(), fn_ctx_user());
    END IF;
    RETURN NULL;
END;
$$;


--
-- Name: fn_orders_after(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_orders_after() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        INSERT INTO order_status_history (order_id, old_status, new_status, changed_by_user_id, change_reason)
        VALUES (NEW.id, NULL, NEW.status, COALESCE(fn_ctx_user(), NEW.passenger_id), COALESCE(fn_ctx_reason(), 'Заказ создан'));
        RETURN NULL;
    END IF;

    INSERT INTO order_status_history (order_id, old_status, new_status, changed_by_user_id, change_reason)
    VALUES (NEW.id, OLD.status, NEW.status, fn_ctx_user(), fn_ctx_reason());

    -- Отмена заказа: отменяем незавершённую поездку и активные запуски диспетчеризации.
    -- Освобождение водителей происходит в триггерах trips и dispatch_runs.
    IF NEW.status = 'CANCELLED' THEN
        UPDATE trips SET status = 'CANCELLED', cancel_reason = COALESCE(fn_ctx_reason(), 'Заказ отменён')
         WHERE order_id = NEW.id AND status IN ('CREATED', 'IN_PROGRESS');
        UPDATE dispatch_runs SET status = 'CANCELLED', finished_at = COALESCE(finished_at, CURRENT_TIMESTAMP)
         WHERE order_id = NEW.id AND status IN ('RUNNING', 'DRIVER_SELECTED');
    END IF;

    -- Водитель отказался или не смог выполнить заказ (-> SEARCHING): запуск помечаем как отклонённый,
    -- незавершённую поездку отменяем (история остаётся), водитель освобождается, заказ ищет другого.
    IF NEW.status = 'SEARCHING' AND OLD.status IN ('DRIVER_ASSIGNED', 'ACCEPTED', 'ARRIVED') THEN
        UPDATE dispatch_runs SET status = 'DRIVER_DECLINED', finished_at = COALESCE(finished_at, CURRENT_TIMESTAMP)
         WHERE order_id = NEW.id AND status = 'DRIVER_SELECTED';
        UPDATE trips SET status = 'CANCELLED', cancel_reason = COALESCE(fn_ctx_reason(), 'Водитель не смог выполнить заказ')
         WHERE order_id = NEW.id AND status = 'CREATED';
    END IF;
    RETURN NULL;
END;
$$;


--
-- Name: fn_orders_before(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_orders_before() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    ok BOOLEAN;
BEGIN
    IF TG_OP = 'INSERT'
       OR NEW.passenger_id IS DISTINCT FROM OLD.passenger_id THEN

        IF NOT EXISTS (
            SELECT 1 FROM users
            WHERE id = NEW.passenger_id AND role = 'PASSENGER'
        ) THEN
            RAISE EXCEPTION 'Пользователь % не является пассажиром',
                NEW.passenger_id USING ERRCODE = '23514';
        END IF;
    END IF;

    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'CREATED' THEN
            RAISE EXCEPTION 'Новый заказ должен иметь статус CREATED';
        END IF;

    ELSIF NEW.status IS DISTINCT FROM OLD.status THEN
        ok := CASE OLD.status
            WHEN 'CREATED' THEN NEW.status IN ('SEARCHING', 'CANCELLED')
            WHEN 'SEARCHING' THEN NEW.status IN ('DRIVER_ASSIGNED', 'NO_DRIVER_FOUND', 'CANCELLED')
            WHEN 'DRIVER_ASSIGNED' THEN NEW.status IN ('ACCEPTED', 'SEARCHING', 'CANCELLED')
            WHEN 'ACCEPTED' THEN NEW.status IN ('ARRIVED', 'SEARCHING', 'CANCELLED')
            WHEN 'ARRIVED' THEN NEW.status IN ('IN_PROGRESS', 'SEARCHING', 'CANCELLED')
            WHEN 'IN_PROGRESS' THEN NEW.status IN ('COMPLETED')
            WHEN 'NO_DRIVER_FOUND' THEN NEW.status IN ('SEARCHING', 'CANCELLED')
            ELSE FALSE
        END;

        IF NOT ok THEN
            RAISE EXCEPTION 'Недопустимый переход статуса заказа: % -> %',
                OLD.status, NEW.status USING ERRCODE = '23514';
        END IF;
    END IF;

    -- Сохраняем ранее установленные временные отметки
    IF TG_OP = 'UPDATE' THEN
        NEW.accepted_at := COALESCE(OLD.accepted_at, NEW.accepted_at);
        NEW.cancelled_at := COALESCE(OLD.cancelled_at, NEW.cancelled_at);
    END IF;

    -- Устанавливаем время при первом соответствующем переходе
    IF NEW.status = 'ACCEPTED' AND NEW.accepted_at IS NULL THEN
        NEW.accepted_at := CURRENT_TIMESTAMP;
    END IF;

    IF NEW.status = 'CANCELLED' AND NEW.cancelled_at IS NULL THEN
        NEW.cancelled_at := CURRENT_TIMESTAMP;
    END IF;

    RETURN NEW;
END;
$$;


--
-- Name: fn_rating_details_after(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_rating_details_after() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE rid BIGINT := COALESCE(NEW.rating_id, OLD.rating_id);
BEGIN
    UPDATE ratings
       SET overall_score = (SELECT ROUND(AVG(score), 1) FROM rating_details WHERE rating_id = rid)
     WHERE id = rid AND EXISTS (SELECT 1 FROM rating_details WHERE rating_id = rid);
    RETURN NULL;
END;
$$;


--
-- Name: fn_rating_details_before(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_rating_details_before() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM rating_factors WHERE id = NEW.factor_id AND active) THEN
        RAISE EXCEPTION 'Критерий % отключён или не существует', NEW.factor_id USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;


--
-- Name: fn_ratings_after(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_ratings_after() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        PERFORM fn_recalc_driver_rating(OLD.driver_id);
    ELSE
        PERFORM fn_recalc_driver_rating(NEW.driver_id);
    END IF;
    RETURN NULL;
END;
$$;


--
-- Name: fn_ratings_before(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_ratings_before() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    t_status VARCHAR; t_driver BIGINT; o_passenger BIGINT;
BEGIN
    SELECT t.status, t.driver_id, o.passenger_id INTO t_status, t_driver, o_passenger
      FROM trips t JOIN orders o ON o.id = t.order_id WHERE t.id = NEW.trip_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Поездка % не найдена', NEW.trip_id USING ERRCODE = '23514';
    END IF;
    IF t_status <> 'COMPLETED' THEN
        RAISE EXCEPTION 'Оценить можно только завершённую поездку' USING ERRCODE = '23514';
    END IF;
    IF NEW.passenger_id <> o_passenger THEN
        RAISE EXCEPTION 'Оценку может оставить только пассажир этой поездки' USING ERRCODE = '23514';
    END IF;
    IF NEW.driver_id <> t_driver THEN
        RAISE EXCEPTION 'Водитель в оценке не совпадает с водителем поездки' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;


--
-- Name: fn_recalc_driver_rating(bigint); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_recalc_driver_rating(p_driver bigint) RETURNS void
    LANGUAGE plpgsql
    AS $$
DECLARE
    n     INTEGER;
    avg_r NUMERIC;
    r0    NUMERIC := fn_setting('rating_prior');
    m     NUMERIC := fn_setting('rating_prior_weight');
BEGIN
    SELECT COUNT(*), AVG(overall_score) INTO n, avg_r FROM ratings WHERE driver_id = p_driver;
    UPDATE driver_profiles
       SET ratings_count = n,
           rating = ROUND(CASE WHEN n = 0 THEN r0 ELSE (n * avg_r + m * r0) / (n + m) END, 3)
     WHERE id = p_driver;
END;
$$;


--
-- Name: fn_release_driver(bigint); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_release_driver(p_driver bigint) RETURNS void
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF p_driver IS NULL THEN RETURN; END IF;
    IF EXISTS (SELECT 1 FROM trips WHERE driver_id = p_driver AND status IN ('CREATED', 'IN_PROGRESS')) THEN RETURN; END IF;
    -- Запуск остаётся DRIVER_SELECTED как история, поэтому учитываем только заказы, которые ещё не завершены
    IF EXISTS (SELECT 1 FROM dispatch_runs r JOIN orders o ON o.id = r.order_id
                WHERE r.selected_driver_id = p_driver AND r.status = 'DRIVER_SELECTED'
                  AND o.status NOT IN ('COMPLETED', 'CANCELLED')
                  AND NOT EXISTS (SELECT 1 FROM trips t WHERE t.order_id = r.order_id
                                   AND t.driver_id = r.selected_driver_id
                                   AND t.status IN ('COMPLETED', 'CANCELLED'))) THEN RETURN; END IF;
    UPDATE driver_profiles SET status = 'AVAILABLE' WHERE id = p_driver AND status IN ('OFFERED', 'BUSY');
END;
$$;


--
-- Name: fn_route_nodes_before(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_route_nodes_before() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF NEW.road_edge_id IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM road_edges WHERE id = NEW.road_edge_id AND target_node_id = NEW.node_id) THEN
        RAISE EXCEPTION 'Участок % не ведёт в узел %', NEW.road_edge_id, NEW.node_id USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;


--
-- Name: fn_setting(character varying); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_setting(p_key character varying) RETURNS numeric
    LANGUAGE plpgsql STABLE
    AS $$
DECLARE v NUMERIC;
BEGIN
    SELECT value INTO v FROM system_settings WHERE key = p_key;
    IF v IS NULL THEN
        RAISE EXCEPTION 'Нет настройки "%" в system_settings', p_key;
    END IF;
    RETURN v;
END;
$$;


--
-- Name: fn_trips_after(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_trips_after() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF NEW.status = 'COMPLETED' AND OLD.status <> 'COMPLETED' THEN
        UPDATE driver_profiles SET completed_orders = completed_orders + 1 WHERE id = NEW.driver_id;
    END IF;
    IF NEW.status IN ('COMPLETED', 'CANCELLED') THEN
        PERFORM fn_release_driver(NEW.driver_id);
    END IF;
    RETURN NULL;
END;
$$;


--
-- Name: fn_trips_after_ins(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_trips_after_ins() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    UPDATE driver_profiles SET status = 'BUSY' WHERE id = NEW.driver_id AND status = 'OFFERED';
    RETURN NULL;
END;
$$;


--
-- Name: fn_trips_before(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_trips_before() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NOT EXISTS (SELECT 1 FROM orders WHERE id = NEW.order_id AND status = 'ACCEPTED') THEN
            RAISE EXCEPTION 'Поездку можно создать только для заказа в статусе ACCEPTED' USING ERRCODE = '23514';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM dispatch_runs WHERE order_id = NEW.order_id
                        AND status = 'DRIVER_SELECTED' AND selected_driver_id = NEW.driver_id) THEN
            RAISE EXCEPTION 'Водитель % не был выбран диспетчеризацией для заказа %', NEW.driver_id, NEW.order_id
                USING ERRCODE = '23514';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM vehicles WHERE id = NEW.vehicle_id AND driver_id = NEW.driver_id AND active) THEN
            RAISE EXCEPTION 'Автомобиль % не является активным автомобилем водителя %', NEW.vehicle_id, NEW.driver_id
                USING ERRCODE = '23514';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM vehicles v, orders o JOIN tariffs tf ON tf.id = o.tariff_id
                        WHERE v.id = NEW.vehicle_id AND o.id = NEW.order_id
                          AND fn_vehicle_suits_tariff(v.vehicle_class, tf.vehicle_class)) THEN
            RAISE EXCEPTION 'Класс автомобиля % не подходит под тариф заказа %', NEW.vehicle_id, NEW.order_id
                USING ERRCODE = '23514';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM driver_profiles WHERE id = NEW.driver_id AND status = 'OFFERED') THEN
            RAISE EXCEPTION 'Водителю % не предлагали заказ (статус не OFFERED)', NEW.driver_id USING ERRCODE = '23514';
        END IF;
    ELSIF OLD.status IN ('COMPLETED', 'CANCELLED') AND NEW.status <> OLD.status THEN
        RAISE EXCEPTION 'Поездка в статусе % уже не может быть изменена', OLD.status USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;


--
-- Name: fn_vehicle_change_after(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_vehicle_change_after() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    UPDATE vehicles SET active = FALSE WHERE id = NEW.old_vehicle_id AND active;
    UPDATE vehicles SET active = TRUE  WHERE id = NEW.new_vehicle_id AND NOT active;
    RETURN NULL;
END;
$$;


--
-- Name: fn_vehicle_change_before(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_vehicle_change_before() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM vehicles WHERE id = NEW.old_vehicle_id AND driver_id = NEW.driver_id) THEN
        RAISE EXCEPTION 'Автомобиль % не принадлежит водителю %', NEW.old_vehicle_id, NEW.driver_id USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM vehicles WHERE id = NEW.new_vehicle_id AND driver_id = NEW.driver_id) THEN
        RAISE EXCEPTION 'Автомобиль % не принадлежит водителю %', NEW.new_vehicle_id, NEW.driver_id USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;


--
-- Name: fn_vehicle_suits_tariff(character varying, character varying); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_vehicle_suits_tariff(v character varying, t character varying) RETURNS boolean
    LANGUAGE sql IMMUTABLE
    AS $$
    SELECT CASE
        WHEN t = 'MINIVAN' OR v = 'MINIVAN' THEN v = t
        ELSE (CASE v WHEN 'ECONOMY' THEN 1 WHEN 'COMFORT' THEN 2 WHEN 'BUSINESS' THEN 3 END)
          >= (CASE t WHEN 'ECONOMY' THEN 1 WHEN 'COMFORT' THEN 2 WHEN 'BUSINESS' THEN 3 END)
    END;
$$;


SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: address_catalog; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.address_catalog (
    id bigint NOT NULL,
    osm_type character varying(10) NOT NULL,
    osm_id bigint NOT NULL,
    display_name text NOT NULL,
    street text,
    house_number text,
    locality text,
    object_name text,
    latitude double precision NOT NULL,
    longitude double precision NOT NULL,
    updated_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT address_catalog_latitude_check CHECK (((latitude >= ('-90'::integer)::double precision) AND (latitude <= (90)::double precision))),
    CONSTRAINT address_catalog_longitude_check CHECK (((longitude >= ('-180'::integer)::double precision) AND (longitude <= (180)::double precision))),
    CONSTRAINT address_catalog_osm_id_check CHECK ((osm_id > 0)),
    CONSTRAINT address_catalog_osm_type_check CHECK (((osm_type)::text = ANY ((ARRAY['node'::character varying, 'way'::character varying, 'relation'::character varying])::text[])))
);


--
-- Name: address_catalog_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.address_catalog ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.address_catalog_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: complaints; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.complaints (
    id bigint NOT NULL,
    trip_id bigint NOT NULL,
    passenger_id bigint NOT NULL,
    driver_id bigint NOT NULL,
    category character varying(50) NOT NULL,
    description text NOT NULL,
    status character varying(30) DEFAULT 'NEW'::character varying NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    reviewed_at timestamp without time zone,
    CONSTRAINT ck_compl_category CHECK (((category)::text = ANY ((ARRAY['DIRTY_CABIN'::character varying, 'BAD_ODOR'::character varying, 'RUDE_BEHAVIOR'::character varying, 'DANGEROUS_DRIVING'::character varying, 'WRONG_ROUTE'::character varying, 'LATENESS'::character varying, 'VEHICLE_MISMATCH'::character varying, 'OTHER'::character varying])::text[]))),
    CONSTRAINT ck_compl_review CHECK (((reviewed_at IS NULL) OR (reviewed_at >= created_at))),
    CONSTRAINT ck_compl_status CHECK (((status)::text = ANY ((ARRAY['NEW'::character varying, 'IN_REVIEW'::character varying, 'RESOLVED'::character varying, 'REJECTED'::character varying])::text[])))
);


--
-- Name: complaints_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.complaints_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: complaints_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.complaints_id_seq OWNED BY public.complaints.id;


--
-- Name: dispatch_candidates; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dispatch_candidates (
    id bigint NOT NULL,
    dispatch_run_id bigint NOT NULL,
    driver_id bigint NOT NULL,
    pickup_eta_minutes numeric(8,2),
    driver_rating numeric(4,3),
    newbie_bonus_minutes numeric(6,3),
    adjusted_cost numeric(10,4),
    candidate_rank integer,
    is_selected boolean DEFAULT false NOT NULL,
    rejection_reason character varying(255),
    pickup_distance_km numeric(8,2),
    CONSTRAINT ck_dc_bonus CHECK (((newbie_bonus_minutes IS NULL) OR (newbie_bonus_minutes >= (0)::numeric))),
    CONSTRAINT ck_dc_dist CHECK (((pickup_distance_km IS NULL) OR (pickup_distance_km >= (0)::numeric))),
    CONSTRAINT ck_dc_eta CHECK (((pickup_eta_minutes IS NULL) OR (pickup_eta_minutes >= (0)::numeric))),
    CONSTRAINT ck_dc_rank CHECK (((candidate_rank IS NULL) OR (candidate_rank > 0))),
    CONSTRAINT ck_dc_rating CHECK (((driver_rating IS NULL) OR ((driver_rating >= (0)::numeric) AND (driver_rating <= (5)::numeric)))),
    CONSTRAINT ck_dc_reject CHECK (((rejection_reason IS NULL) OR (is_selected = false)))
);


--
-- Name: dispatch_candidates_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.dispatch_candidates_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: dispatch_candidates_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.dispatch_candidates_id_seq OWNED BY public.dispatch_candidates.id;


--
-- Name: dispatch_runs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dispatch_runs (
    id bigint NOT NULL,
    order_id bigint NOT NULL,
    run_number integer NOT NULL,
    algorithm character varying(30) NOT NULL,
    batch_key character varying(64),
    status character varying(30) DEFAULT 'RUNNING'::character varying NOT NULL,
    started_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    finished_at timestamp without time zone,
    selected_driver_id bigint,
    selection_reason text,
    CONSTRAINT ck_dr_algorithm CHECK (((algorithm)::text = ANY ((ARRAY['NEAREST_DRIVER'::character varying, 'SEQUENTIAL'::character varying, 'HUNGARIAN'::character varying])::text[]))),
    CONSTRAINT ck_dr_number CHECK ((run_number > 0)),
    CONSTRAINT ck_dr_selected CHECK ((((status)::text <> 'DRIVER_SELECTED'::text) OR (selected_driver_id IS NOT NULL))),
    CONSTRAINT ck_dr_status CHECK (((status)::text = ANY ((ARRAY['RUNNING'::character varying, 'DRIVER_SELECTED'::character varying, 'DRIVER_DECLINED'::character varying, 'NO_CANDIDATES'::character varying, 'FAILED'::character varying, 'CANCELLED'::character varying])::text[]))),
    CONSTRAINT ck_dr_times CHECK (((finished_at IS NULL) OR (finished_at >= started_at)))
);


--
-- Name: dispatch_runs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.dispatch_runs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: dispatch_runs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.dispatch_runs_id_seq OWNED BY public.dispatch_runs.id;


--
-- Name: driver_locations; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.driver_locations (
    id bigint NOT NULL,
    driver_id bigint NOT NULL,
    simulation_run_id bigint,
    latitude numeric(10,7) NOT NULL,
    longitude numeric(10,7) NOT NULL,
    speed_kmh numeric(6,2),
    heading_degrees numeric(6,2),
    source character varying(20) NOT NULL,
    recorded_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_dl_heading CHECK (((heading_degrees IS NULL) OR ((heading_degrees >= (0)::numeric) AND (heading_degrees <= (360)::numeric)))),
    CONSTRAINT ck_dl_lat CHECK (((latitude >= ('-90'::integer)::numeric) AND (latitude <= (90)::numeric))),
    CONSTRAINT ck_dl_lon CHECK (((longitude >= ('-180'::integer)::numeric) AND (longitude <= (180)::numeric))),
    CONSTRAINT ck_dl_source CHECK (((source)::text = ANY ((ARRAY['GPS'::character varying, 'SIMULATION'::character varying, 'MANUAL'::character varying])::text[]))),
    CONSTRAINT ck_dl_speed CHECK (((speed_kmh IS NULL) OR (speed_kmh >= (0)::numeric)))
);


--
-- Name: driver_locations_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.driver_locations_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: driver_locations_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.driver_locations_id_seq OWNED BY public.driver_locations.id;


--
-- Name: driver_profiles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.driver_profiles (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    status character varying(30) DEFAULT 'OFFLINE'::character varying NOT NULL,
    rating numeric(4,3) DEFAULT 4.500 NOT NULL,
    ratings_count integer DEFAULT 0 NOT NULL,
    completed_orders integer DEFAULT 0 NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_driver_done CHECK ((completed_orders >= 0)),
    CONSTRAINT ck_driver_rating CHECK (((rating >= (0)::numeric) AND (rating <= (5)::numeric))),
    CONSTRAINT ck_driver_rcount CHECK ((ratings_count >= 0)),
    CONSTRAINT ck_driver_status CHECK (((status)::text = ANY ((ARRAY['OFFLINE'::character varying, 'AVAILABLE'::character varying, 'OFFERED'::character varying, 'BUSY'::character varying, 'ON_BREAK'::character varying, 'SUSPENDED'::character varying])::text[])))
);


--
-- Name: driver_profiles_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.driver_profiles_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: driver_profiles_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.driver_profiles_id_seq OWNED BY public.driver_profiles.id;


--
-- Name: driver_status_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.driver_status_history (
    id bigint NOT NULL,
    driver_id bigint NOT NULL,
    old_status character varying(30),
    new_status character varying(30) NOT NULL,
    changed_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    change_reason character varying(255),
    changed_by_user_id bigint,
    CONSTRAINT ck_dsh_new CHECK (((new_status)::text = ANY ((ARRAY['OFFLINE'::character varying, 'AVAILABLE'::character varying, 'OFFERED'::character varying, 'BUSY'::character varying, 'ON_BREAK'::character varying, 'SUSPENDED'::character varying])::text[]))),
    CONSTRAINT ck_dsh_old CHECK (((old_status IS NULL) OR ((old_status)::text = ANY ((ARRAY['OFFLINE'::character varying, 'AVAILABLE'::character varying, 'OFFERED'::character varying, 'BUSY'::character varying, 'ON_BREAK'::character varying, 'SUSPENDED'::character varying])::text[]))))
);


--
-- Name: driver_status_history_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.driver_status_history_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: driver_status_history_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.driver_status_history_id_seq OWNED BY public.driver_status_history.id;


--
-- Name: order_status_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.order_status_history (
    id bigint NOT NULL,
    order_id bigint NOT NULL,
    old_status character varying(30),
    new_status character varying(30) NOT NULL,
    changed_by_user_id bigint,
    change_reason character varying(255),
    changed_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_osh_new CHECK (((new_status)::text = ANY ((ARRAY['CREATED'::character varying, 'SEARCHING'::character varying, 'DRIVER_ASSIGNED'::character varying, 'ACCEPTED'::character varying, 'ARRIVED'::character varying, 'IN_PROGRESS'::character varying, 'COMPLETED'::character varying, 'CANCELLED'::character varying, 'NO_DRIVER_FOUND'::character varying])::text[]))),
    CONSTRAINT ck_osh_old CHECK (((old_status IS NULL) OR ((old_status)::text = ANY ((ARRAY['CREATED'::character varying, 'SEARCHING'::character varying, 'DRIVER_ASSIGNED'::character varying, 'ACCEPTED'::character varying, 'ARRIVED'::character varying, 'IN_PROGRESS'::character varying, 'COMPLETED'::character varying, 'CANCELLED'::character varying, 'NO_DRIVER_FOUND'::character varying])::text[]))))
);


--
-- Name: order_status_history_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.order_status_history_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: order_status_history_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.order_status_history_id_seq OWNED BY public.order_status_history.id;


--
-- Name: orders; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.orders (
    id bigint NOT NULL,
    passenger_id bigint NOT NULL,
    tariff_id bigint NOT NULL,
    status character varying(30) DEFAULT 'CREATED'::character varying NOT NULL,
    pickup_address character varying(255) NOT NULL,
    pickup_latitude numeric(10,7) NOT NULL,
    pickup_longitude numeric(10,7) NOT NULL,
    destination_address character varying(255) NOT NULL,
    destination_latitude numeric(10,7) NOT NULL,
    destination_longitude numeric(10,7) NOT NULL,
    estimated_distance_km numeric(10,2) NOT NULL,
    estimated_duration_minutes integer NOT NULL,
    demand_coefficient numeric(4,2) DEFAULT 1.00 NOT NULL,
    estimated_fare numeric(10,2) NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    accepted_at timestamp without time zone,
    cancelled_at timestamp without time zone,
    CONSTRAINT ck_orders_cancelled CHECK ((((status)::text = 'CANCELLED'::text) = (cancelled_at IS NOT NULL))),
    CONSTRAINT ck_orders_demand CHECK (((demand_coefficient > (0)::numeric) AND (demand_coefficient <= (5)::numeric))),
    CONSTRAINT ck_orders_dest_lat CHECK (((destination_latitude >= ('-90'::integer)::numeric) AND (destination_latitude <= (90)::numeric))),
    CONSTRAINT ck_orders_dest_lon CHECK (((destination_longitude >= ('-180'::integer)::numeric) AND (destination_longitude <= (180)::numeric))),
    CONSTRAINT ck_orders_distance CHECK ((estimated_distance_km >= (0)::numeric)),
    CONSTRAINT ck_orders_duration CHECK ((estimated_duration_minutes > 0)),
    CONSTRAINT ck_orders_fare CHECK ((estimated_fare >= (0)::numeric)),
    CONSTRAINT ck_orders_pick_lat CHECK (((pickup_latitude >= ('-90'::integer)::numeric) AND (pickup_latitude <= (90)::numeric))),
    CONSTRAINT ck_orders_pick_lon CHECK (((pickup_longitude >= ('-180'::integer)::numeric) AND (pickup_longitude <= (180)::numeric))),
    CONSTRAINT ck_orders_status CHECK (((status)::text = ANY ((ARRAY['CREATED'::character varying, 'SEARCHING'::character varying, 'DRIVER_ASSIGNED'::character varying, 'ACCEPTED'::character varying, 'ARRIVED'::character varying, 'IN_PROGRESS'::character varying, 'COMPLETED'::character varying, 'CANCELLED'::character varying, 'NO_DRIVER_FOUND'::character varying])::text[])))
);


--
-- Name: orders_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.orders_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: orders_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.orders_id_seq OWNED BY public.orders.id;


--
-- Name: payments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payments (
    id bigint NOT NULL,
    order_id bigint NOT NULL,
    amount numeric(10,2) NOT NULL,
    currency character(3) DEFAULT 'KGS'::bpchar NOT NULL,
    payment_method character varying(30) NOT NULL,
    status character varying(30) DEFAULT 'PENDING'::character varying NOT NULL,
    provider_transaction_id character varying(150),
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    paid_at timestamp without time zone,
    CONSTRAINT ck_pay_amount CHECK ((amount >= (0)::numeric)),
    CONSTRAINT ck_pay_method CHECK (((payment_method)::text = ANY ((ARRAY['CASH'::character varying, 'CARD'::character varying, 'ONLINE'::character varying])::text[]))),
    CONSTRAINT ck_pay_paid CHECK ((((status)::text <> 'PAID'::text) OR (paid_at IS NOT NULL))),
    CONSTRAINT ck_pay_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROCESSING'::character varying, 'PAID'::character varying, 'FAILED'::character varying, 'CANCELLED'::character varying, 'REFUNDED'::character varying])::text[])))
);


--
-- Name: payments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: payments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payments_id_seq OWNED BY public.payments.id;


--
-- Name: rating_details; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.rating_details (
    id bigint NOT NULL,
    rating_id bigint NOT NULL,
    factor_id bigint NOT NULL,
    score integer NOT NULL,
    CONSTRAINT ck_rd_score CHECK (((score >= 1) AND (score <= 5)))
);


--
-- Name: rating_factors; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.rating_factors (
    id bigint NOT NULL,
    name character varying(100) NOT NULL,
    description text,
    active boolean DEFAULT true NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL
);


--
-- Name: ratings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ratings (
    id bigint NOT NULL,
    trip_id bigint NOT NULL,
    passenger_id bigint NOT NULL,
    driver_id bigint NOT NULL,
    overall_score numeric(2,1) NOT NULL,
    comment text,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_ratings_score CHECK (((overall_score >= (1)::numeric) AND (overall_score <= (5)::numeric)))
);


--
-- Name: users; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.users (
    id bigint NOT NULL,
    full_name character varying(150) NOT NULL,
    phone character varying(20) NOT NULL,
    email character varying(150),
    password_hash character varying(255) NOT NULL,
    role character varying(20) NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_users_email CHECK (((email IS NULL) OR ((email)::text ~~ '%_@_%'::text))),
    CONSTRAINT ck_users_phone CHECK (((phone)::text ~ '^\+?[0-9]{9,15}$'::text)),
    CONSTRAINT ck_users_role CHECK (((role)::text = ANY ((ARRAY['PASSENGER'::character varying, 'DRIVER'::character varying, 'ADMIN'::character varying])::text[])))
);


--
-- Name: problematic_drivers; Type: VIEW; Schema: public; Owner: -
--

CREATE VIEW public.problematic_drivers AS
 WITH compl AS (
         SELECT complaints.driver_id,
            count(*) AS cnt,
            max(complaints.created_at) AS last_complaint
           FROM public.complaints
          GROUP BY complaints.driver_id
        ), top_category AS (
         SELECT DISTINCT ON (x.driver_id) x.driver_id,
            x.category
           FROM ( SELECT complaints.driver_id,
                    complaints.category,
                    count(*) AS n,
                    max(complaints.created_at) AS m
                   FROM public.complaints
                  GROUP BY complaints.driver_id, complaints.category) x
          ORDER BY x.driver_id, x.n DESC, x.m DESC
        ), rate AS (
         SELECT ratings.driver_id,
            avg(ratings.overall_score) AS avg_score,
            max(ratings.created_at) FILTER (WHERE (ratings.overall_score <= (3)::numeric)) AS last_low
           FROM public.ratings
          GROUP BY ratings.driver_id
        ), worst_factor AS (
         SELECT DISTINCT ON (r_1.driver_id) r_1.driver_id,
            f.name AS factor_name
           FROM ((public.rating_details d
             JOIN public.ratings r_1 ON ((r_1.id = d.rating_id)))
             JOIN public.rating_factors f ON ((f.id = d.factor_id)))
          GROUP BY r_1.driver_id, f.name
          ORDER BY r_1.driver_id, (avg(d.score)), f.name
        )
 SELECT dp.id AS driver_id,
    u.full_name AS driver_name,
    COALESCE(c.cnt, (0)::bigint) AS complaint_count,
    round(r.avg_score, 2) AS average_rating,
    COALESCE(tc.category, wf.factor_name) AS main_problem,
        CASE
            WHEN ((COALESCE(c.cnt, (0)::bigint) >= 10) OR (r.avg_score < 3.0)) THEN 'CRITICAL'::text
            WHEN ((COALESCE(c.cnt, (0)::bigint) >= 5) OR (r.avg_score < 3.5)) THEN 'HIGH'::text
            WHEN ((COALESCE(c.cnt, (0)::bigint) >= 2) OR (r.avg_score < 4.0)) THEN 'MEDIUM'::text
            ELSE 'LOW'::text
        END AS risk_level,
    GREATEST(c.last_complaint, r.last_low) AS last_problem_at
   FROM (((((public.driver_profiles dp
     JOIN public.users u ON ((u.id = dp.user_id)))
     LEFT JOIN compl c ON ((c.driver_id = dp.id)))
     LEFT JOIN top_category tc ON ((tc.driver_id = dp.id)))
     LEFT JOIN rate r ON ((r.driver_id = dp.id)))
     LEFT JOIN worst_factor wf ON ((wf.driver_id = dp.id)))
  WHERE ((COALESCE(c.cnt, (0)::bigint) > 0) OR (r.avg_score < 4.0));


--
-- Name: rating_details_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.rating_details_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: rating_details_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.rating_details_id_seq OWNED BY public.rating_details.id;


--
-- Name: rating_factors_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.rating_factors_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: rating_factors_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.rating_factors_id_seq OWNED BY public.rating_factors.id;


--
-- Name: ratings_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.ratings_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: ratings_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.ratings_id_seq OWNED BY public.ratings.id;


--
-- Name: road_closures; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.road_closures (
    id bigint NOT NULL,
    road_edge_id bigint NOT NULL,
    starts_at timestamp without time zone NOT NULL,
    ends_at timestamp without time zone,
    reason character varying(255),
    created_by_user_id bigint,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_rc_period CHECK (((ends_at IS NULL) OR (ends_at > starts_at)))
);


--
-- Name: road_closures_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.road_closures_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: road_closures_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.road_closures_id_seq OWNED BY public.road_closures.id;


--
-- Name: road_edges; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.road_edges (
    id bigint NOT NULL,
    osm_way_id bigint,
    source_node_id bigint NOT NULL,
    target_node_id bigint NOT NULL,
    sequence_number integer,
    distance_meters numeric(10,2) NOT NULL,
    road_type character varying(50) NOT NULL,
    max_speed_kmh integer,
    one_way boolean DEFAULT false NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_re_distance CHECK ((distance_meters > (0)::numeric)),
    CONSTRAINT ck_re_nodes CHECK ((source_node_id <> target_node_id)),
    CONSTRAINT ck_re_speed CHECK (((max_speed_kmh IS NULL) OR (max_speed_kmh > 0)))
);


--
-- Name: road_edges_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.road_edges_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: road_edges_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.road_edges_id_seq OWNED BY public.road_edges.id;


--
-- Name: road_nodes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.road_nodes (
    id bigint NOT NULL,
    osm_node_id bigint,
    latitude numeric(10,7) NOT NULL,
    longitude numeric(10,7) NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_rn_lat CHECK (((latitude >= ('-90'::integer)::numeric) AND (latitude <= (90)::numeric))),
    CONSTRAINT ck_rn_lon CHECK (((longitude >= ('-180'::integer)::numeric) AND (longitude <= (180)::numeric)))
);


--
-- Name: road_nodes_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.road_nodes_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: road_nodes_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.road_nodes_id_seq OWNED BY public.road_nodes.id;


--
-- Name: road_traffic; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.road_traffic (
    id bigint NOT NULL,
    snapshot_id bigint NOT NULL,
    road_edge_id bigint NOT NULL,
    traffic_level character varying(20) NOT NULL,
    current_speed_kmh numeric(6,2),
    free_flow_speed_kmh numeric(6,2),
    estimated_delay_seconds integer,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_rt_current CHECK (((current_speed_kmh IS NULL) OR (current_speed_kmh >= (0)::numeric))),
    CONSTRAINT ck_rt_delay CHECK (((estimated_delay_seconds IS NULL) OR (estimated_delay_seconds >= 0))),
    CONSTRAINT ck_rt_free CHECK (((free_flow_speed_kmh IS NULL) OR (free_flow_speed_kmh > (0)::numeric))),
    CONSTRAINT ck_rt_level CHECK (((traffic_level)::text = ANY ((ARRAY['FREE'::character varying, 'LOW'::character varying, 'MEDIUM'::character varying, 'HIGH'::character varying, 'JAM'::character varying, 'UNKNOWN'::character varying])::text[])))
);


--
-- Name: road_traffic_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.road_traffic_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: road_traffic_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.road_traffic_id_seq OWNED BY public.road_traffic.id;


--
-- Name: route_nodes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.route_nodes (
    id bigint NOT NULL,
    route_id bigint NOT NULL,
    sequence_number integer NOT NULL,
    node_id bigint NOT NULL,
    road_edge_id bigint,
    cumulative_distance_meters numeric(12,2),
    cumulative_duration_seconds integer,
    CONSTRAINT ck_rnodes_dist CHECK (((cumulative_distance_meters IS NULL) OR (cumulative_distance_meters >= (0)::numeric))),
    CONSTRAINT ck_rnodes_dur CHECK (((cumulative_duration_seconds IS NULL) OR (cumulative_duration_seconds >= 0))),
    CONSTRAINT uq_rnodes_seq CHECK ((sequence_number > 0))
);


--
-- Name: route_nodes_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.route_nodes_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: route_nodes_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.route_nodes_id_seq OWNED BY public.route_nodes.id;


--
-- Name: routes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.routes (
    id bigint NOT NULL,
    order_id bigint NOT NULL,
    traffic_snapshot_id bigint,
    start_node_id bigint NOT NULL,
    end_node_id bigint NOT NULL,
    route_type character varying(20) DEFAULT 'TRIP'::character varying NOT NULL,
    algorithm character varying(30) NOT NULL,
    status character varying(30) DEFAULT 'CALCULATED'::character varying NOT NULL,
    total_distance_meters numeric(12,2),
    estimated_duration_seconds integer,
    computation_time_ms numeric(10,3),
    visited_nodes integer,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_routes_algo CHECK (((algorithm)::text = ANY ((ARRAY['ASTAR'::character varying, 'DIJKSTRA'::character varying, 'MANUAL'::character varying])::text[]))),
    CONSTRAINT ck_routes_dist CHECK (((total_distance_meters IS NULL) OR (total_distance_meters >= (0)::numeric))),
    CONSTRAINT ck_routes_dur CHECK (((estimated_duration_seconds IS NULL) OR (estimated_duration_seconds >= 0))),
    CONSTRAINT ck_routes_nodes CHECK ((((route_type)::text = 'TO_PICKUP'::text) OR (start_node_id <> end_node_id))),
    CONSTRAINT ck_routes_status CHECK (((status)::text = ANY ((ARRAY['CALCULATED'::character varying, 'FAILED'::character varying, 'SELECTED'::character varying, 'REPLACED'::character varying])::text[]))),
    CONSTRAINT ck_routes_time CHECK (((computation_time_ms IS NULL) OR (computation_time_ms >= (0)::numeric))),
    CONSTRAINT ck_routes_type CHECK (((route_type)::text = ANY ((ARRAY['TO_PICKUP'::character varying, 'TRIP'::character varying])::text[]))),
    CONSTRAINT ck_routes_visit CHECK (((visited_nodes IS NULL) OR (visited_nodes >= 0)))
);


--
-- Name: routes_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.routes_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: routes_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.routes_id_seq OWNED BY public.routes.id;


--
-- Name: simulation_metrics; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.simulation_metrics (
    id bigint NOT NULL,
    simulation_run_id bigint NOT NULL,
    metric_name character varying(100) NOT NULL,
    metric_value numeric(14,4) NOT NULL,
    unit character varying(30),
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL
);


--
-- Name: simulation_metrics_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.simulation_metrics_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: simulation_metrics_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.simulation_metrics_id_seq OWNED BY public.simulation_metrics.id;


--
-- Name: simulation_runs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.simulation_runs (
    id bigint NOT NULL,
    started_by_user_id bigint,
    name character varying(150),
    algorithm_name character varying(50) NOT NULL,
    driver_count integer NOT NULL,
    order_count integer NOT NULL,
    traffic_level character varying(20) NOT NULL,
    random_seed bigint,
    status character varying(30) DEFAULT 'CREATED'::character varying NOT NULL,
    started_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    finished_at timestamp without time zone,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_sim_algo CHECK (((algorithm_name)::text = ANY ((ARRAY['NEAREST_DRIVER'::character varying, 'SEQUENTIAL'::character varying, 'HUNGARIAN'::character varying])::text[]))),
    CONSTRAINT ck_sim_drivers CHECK ((driver_count > 0)),
    CONSTRAINT ck_sim_orders CHECK ((order_count > 0)),
    CONSTRAINT ck_sim_status CHECK (((status)::text = ANY ((ARRAY['CREATED'::character varying, 'RUNNING'::character varying, 'COMPLETED'::character varying, 'FAILED'::character varying, 'CANCELLED'::character varying])::text[]))),
    CONSTRAINT ck_sim_times CHECK (((finished_at IS NULL) OR (finished_at >= started_at))),
    CONSTRAINT ck_sim_traffic CHECK (((traffic_level)::text = ANY ((ARRAY['LOW'::character varying, 'MEDIUM'::character varying, 'HIGH'::character varying, 'JAM'::character varying])::text[])))
);


--
-- Name: simulation_runs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.simulation_runs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: simulation_runs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.simulation_runs_id_seq OWNED BY public.simulation_runs.id;


--
-- Name: system_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.system_settings (
    key character varying(100) NOT NULL,
    value numeric(14,4) NOT NULL,
    description text,
    updated_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL
);


--
-- Name: tariffs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.tariffs (
    id bigint NOT NULL,
    name character varying(100) NOT NULL,
    description text,
    vehicle_class character varying(50) NOT NULL,
    base_fare numeric(10,2) NOT NULL,
    price_per_km numeric(10,2) NOT NULL,
    price_per_minute numeric(10,2) NOT NULL,
    minimum_fare numeric(10,2) NOT NULL,
    commission_rate numeric(5,4) DEFAULT 0.10 NOT NULL,
    currency character(3) DEFAULT 'KGS'::bpchar NOT NULL,
    active boolean DEFAULT true NOT NULL,
    valid_from timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    valid_until timestamp without time zone,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    code character varying(30) NOT NULL,
    dispatch_mode character varying(20) DEFAULT 'BALANCED'::character varying NOT NULL,
    max_pickup_minutes numeric(5,2),
    CONSTRAINT ck_tariffs_cap CHECK (((max_pickup_minutes IS NULL) OR (max_pickup_minutes > (0)::numeric))),
    CONSTRAINT ck_tariffs_class CHECK (((vehicle_class)::text = ANY ((ARRAY['ECONOMY'::character varying, 'COMFORT'::character varying, 'BUSINESS'::character varying, 'MINIVAN'::character varying])::text[]))),
    CONSTRAINT ck_tariffs_code CHECK (((code)::text = ANY ((ARRAY['ECONOMY'::character varying, 'COMFORT'::character varying, 'BUSINESS'::character varying, 'EXPRESS'::character varying, 'MINIVAN'::character varying])::text[]))),
    CONSTRAINT ck_tariffs_comm CHECK (((commission_rate >= (0)::numeric) AND (commission_rate <= (1)::numeric))),
    CONSTRAINT ck_tariffs_min CHECK ((minimum_fare > (0)::numeric)),
    CONSTRAINT ck_tariffs_mode CHECK (((dispatch_mode)::text = ANY ((ARRAY['BALANCED'::character varying, 'FASTEST'::character varying])::text[]))),
    CONSTRAINT ck_tariffs_money CHECK (((base_fare >= (0)::numeric) AND (price_per_km >= (0)::numeric) AND (price_per_minute >= (0)::numeric))),
    CONSTRAINT ck_tariffs_period CHECK (((valid_until IS NULL) OR (valid_until > valid_from)))
);


--
-- Name: tariffs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.tariffs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: tariffs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.tariffs_id_seq OWNED BY public.tariffs.id;


--
-- Name: traffic_snapshots; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.traffic_snapshots (
    id bigint NOT NULL,
    source character varying(100),
    captured_at timestamp without time zone NOT NULL,
    received_at timestamp without time zone,
    status character varying(30) NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_ts_status CHECK (((status)::text = ANY ((ARRAY['SUCCESS'::character varying, 'PARTIAL'::character varying, 'FAILED'::character varying])::text[])))
);


--
-- Name: traffic_coefficients; Type: VIEW; Schema: public; Owner: -
--

CREATE VIEW public.traffic_coefficients AS
 SELECT rt.road_edge_id,
    (EXTRACT(isodow FROM s.captured_at))::integer AS day_of_week,
    (EXTRACT(hour FROM s.captured_at))::integer AS hour_of_day,
    round(avg(GREATEST((rt.free_flow_speed_kmh / rt.current_speed_kmh), 1.0)), 4) AS avg_coefficient,
    count(*) AS observations
   FROM (public.road_traffic rt
     JOIN public.traffic_snapshots s ON ((s.id = rt.snapshot_id)))
  WHERE (((s.status)::text = ANY ((ARRAY['SUCCESS'::character varying, 'PARTIAL'::character varying])::text[])) AND (rt.current_speed_kmh > (0)::numeric) AND (rt.free_flow_speed_kmh > (0)::numeric))
  GROUP BY rt.road_edge_id, (EXTRACT(isodow FROM s.captured_at)), (EXTRACT(hour FROM s.captured_at));


--
-- Name: traffic_snapshots_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.traffic_snapshots_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: traffic_snapshots_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.traffic_snapshots_id_seq OWNED BY public.traffic_snapshots.id;


--
-- Name: trips; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.trips (
    id bigint NOT NULL,
    order_id bigint NOT NULL,
    driver_id bigint NOT NULL,
    vehicle_id bigint NOT NULL,
    started_at timestamp without time zone,
    completed_at timestamp without time zone,
    actual_distance_km numeric(10,2),
    actual_duration_minutes integer,
    pickup_distance_km numeric(10,2),
    final_fare numeric(10,2),
    fuel_cost numeric(10,2),
    commission_amount numeric(10,2),
    driver_earnings numeric(10,2),
    status character varying(30) DEFAULT 'CREATED'::character varying NOT NULL,
    cancel_reason character varying(255),
    CONSTRAINT ck_trips_comm CHECK (((commission_amount IS NULL) OR (commission_amount >= (0)::numeric))),
    CONSTRAINT ck_trips_completed CHECK ((((status)::text <> 'COMPLETED'::text) OR ((started_at IS NOT NULL) AND (completed_at IS NOT NULL) AND (final_fare IS NOT NULL)))),
    CONSTRAINT ck_trips_distance CHECK (((actual_distance_km IS NULL) OR (actual_distance_km >= (0)::numeric))),
    CONSTRAINT ck_trips_duration CHECK (((actual_duration_minutes IS NULL) OR (actual_duration_minutes >= 0))),
    CONSTRAINT ck_trips_fare CHECK (((final_fare IS NULL) OR (final_fare >= (0)::numeric))),
    CONSTRAINT ck_trips_fuel CHECK (((fuel_cost IS NULL) OR (fuel_cost >= (0)::numeric))),
    CONSTRAINT ck_trips_pickup CHECK (((pickup_distance_km IS NULL) OR (pickup_distance_km >= (0)::numeric))),
    CONSTRAINT ck_trips_status CHECK (((status)::text = ANY ((ARRAY['CREATED'::character varying, 'IN_PROGRESS'::character varying, 'COMPLETED'::character varying, 'CANCELLED'::character varying])::text[]))),
    CONSTRAINT ck_trips_times CHECK (((completed_at IS NULL) OR (started_at IS NULL) OR (completed_at >= started_at)))
);


--
-- Name: trips_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.trips_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: trips_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.trips_id_seq OWNED BY public.trips.id;


--
-- Name: users_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.users_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: users_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.users_id_seq OWNED BY public.users.id;


--
-- Name: vehicle_change_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vehicle_change_history (
    id bigint NOT NULL,
    driver_id bigint NOT NULL,
    old_vehicle_id bigint NOT NULL,
    new_vehicle_id bigint NOT NULL,
    changed_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    change_reason character varying(255),
    CONSTRAINT ck_vch_different CHECK ((old_vehicle_id <> new_vehicle_id))
);


--
-- Name: vehicle_change_history_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.vehicle_change_history_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: vehicle_change_history_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.vehicle_change_history_id_seq OWNED BY public.vehicle_change_history.id;


--
-- Name: vehicles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vehicles (
    id bigint NOT NULL,
    driver_id bigint NOT NULL,
    plate_number character varying(20) NOT NULL,
    brand character varying(100) NOT NULL,
    model character varying(100) NOT NULL,
    color character varying(50) NOT NULL,
    vehicle_class character varying(50) NOT NULL,
    fuel_consumption_l_per_100km numeric(4,1) DEFAULT 8.0 NOT NULL,
    active boolean DEFAULT true NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_vehicles_class CHECK (((vehicle_class)::text = ANY ((ARRAY['ECONOMY'::character varying, 'COMFORT'::character varying, 'BUSINESS'::character varying, 'MINIVAN'::character varying])::text[]))),
    CONSTRAINT ck_vehicles_fuel CHECK (((fuel_consumption_l_per_100km > (0)::numeric) AND (fuel_consumption_l_per_100km <= (40)::numeric)))
);


--
-- Name: vehicles_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.vehicles_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: vehicles_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.vehicles_id_seq OWNED BY public.vehicles.id;


--
-- Name: complaints id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.complaints ALTER COLUMN id SET DEFAULT nextval('public.complaints_id_seq'::regclass);


--
-- Name: dispatch_candidates id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dispatch_candidates ALTER COLUMN id SET DEFAULT nextval('public.dispatch_candidates_id_seq'::regclass);


--
-- Name: dispatch_runs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dispatch_runs ALTER COLUMN id SET DEFAULT nextval('public.dispatch_runs_id_seq'::regclass);


--
-- Name: driver_locations id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_locations ALTER COLUMN id SET DEFAULT nextval('public.driver_locations_id_seq'::regclass);


--
-- Name: driver_profiles id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_profiles ALTER COLUMN id SET DEFAULT nextval('public.driver_profiles_id_seq'::regclass);


--
-- Name: driver_status_history id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_status_history ALTER COLUMN id SET DEFAULT nextval('public.driver_status_history_id_seq'::regclass);


--
-- Name: order_status_history id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.order_status_history ALTER COLUMN id SET DEFAULT nextval('public.order_status_history_id_seq'::regclass);


--
-- Name: orders id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.orders ALTER COLUMN id SET DEFAULT nextval('public.orders_id_seq'::regclass);


--
-- Name: payments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payments ALTER COLUMN id SET DEFAULT nextval('public.payments_id_seq'::regclass);


--
-- Name: rating_details id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rating_details ALTER COLUMN id SET DEFAULT nextval('public.rating_details_id_seq'::regclass);


--
-- Name: rating_factors id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rating_factors ALTER COLUMN id SET DEFAULT nextval('public.rating_factors_id_seq'::regclass);


--
-- Name: ratings id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ratings ALTER COLUMN id SET DEFAULT nextval('public.ratings_id_seq'::regclass);


--
-- Name: road_closures id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_closures ALTER COLUMN id SET DEFAULT nextval('public.road_closures_id_seq'::regclass);


--
-- Name: road_edges id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_edges ALTER COLUMN id SET DEFAULT nextval('public.road_edges_id_seq'::regclass);


--
-- Name: road_nodes id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_nodes ALTER COLUMN id SET DEFAULT nextval('public.road_nodes_id_seq'::regclass);


--
-- Name: road_traffic id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_traffic ALTER COLUMN id SET DEFAULT nextval('public.road_traffic_id_seq'::regclass);


--
-- Name: route_nodes id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.route_nodes ALTER COLUMN id SET DEFAULT nextval('public.route_nodes_id_seq'::regclass);


--
-- Name: routes id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.routes ALTER COLUMN id SET DEFAULT nextval('public.routes_id_seq'::regclass);


--
-- Name: simulation_metrics id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.simulation_metrics ALTER COLUMN id SET DEFAULT nextval('public.simulation_metrics_id_seq'::regclass);


--
-- Name: simulation_runs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.simulation_runs ALTER COLUMN id SET DEFAULT nextval('public.simulation_runs_id_seq'::regclass);


--
-- Name: tariffs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tariffs ALTER COLUMN id SET DEFAULT nextval('public.tariffs_id_seq'::regclass);


--
-- Name: traffic_snapshots id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.traffic_snapshots ALTER COLUMN id SET DEFAULT nextval('public.traffic_snapshots_id_seq'::regclass);


--
-- Name: trips id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.trips ALTER COLUMN id SET DEFAULT nextval('public.trips_id_seq'::regclass);


--
-- Name: users id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users ALTER COLUMN id SET DEFAULT nextval('public.users_id_seq'::regclass);


--
-- Name: vehicle_change_history id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_change_history ALTER COLUMN id SET DEFAULT nextval('public.vehicle_change_history_id_seq'::regclass);


--
-- Name: vehicles id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicles ALTER COLUMN id SET DEFAULT nextval('public.vehicles_id_seq'::regclass);


--
-- Name: address_catalog address_catalog_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.address_catalog
    ADD CONSTRAINT address_catalog_pkey PRIMARY KEY (id);


--
-- Name: complaints complaints_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.complaints
    ADD CONSTRAINT complaints_pkey PRIMARY KEY (id);


--
-- Name: dispatch_candidates dispatch_candidates_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dispatch_candidates
    ADD CONSTRAINT dispatch_candidates_pkey PRIMARY KEY (id);


--
-- Name: dispatch_runs dispatch_runs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dispatch_runs
    ADD CONSTRAINT dispatch_runs_pkey PRIMARY KEY (id);


--
-- Name: driver_locations driver_locations_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_locations
    ADD CONSTRAINT driver_locations_pkey PRIMARY KEY (id);


--
-- Name: driver_profiles driver_profiles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_profiles
    ADD CONSTRAINT driver_profiles_pkey PRIMARY KEY (id);


--
-- Name: driver_profiles driver_profiles_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_profiles
    ADD CONSTRAINT driver_profiles_user_id_key UNIQUE (user_id);


--
-- Name: driver_status_history driver_status_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_status_history
    ADD CONSTRAINT driver_status_history_pkey PRIMARY KEY (id);


--
-- Name: order_status_history order_status_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.order_status_history
    ADD CONSTRAINT order_status_history_pkey PRIMARY KEY (id);


--
-- Name: orders orders_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT orders_pkey PRIMARY KEY (id);


--
-- Name: payments payments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payments
    ADD CONSTRAINT payments_pkey PRIMARY KEY (id);


--
-- Name: payments payments_provider_transaction_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payments
    ADD CONSTRAINT payments_provider_transaction_id_key UNIQUE (provider_transaction_id);


--
-- Name: rating_details rating_details_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rating_details
    ADD CONSTRAINT rating_details_pkey PRIMARY KEY (id);


--
-- Name: rating_factors rating_factors_name_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rating_factors
    ADD CONSTRAINT rating_factors_name_key UNIQUE (name);


--
-- Name: rating_factors rating_factors_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rating_factors
    ADD CONSTRAINT rating_factors_pkey PRIMARY KEY (id);


--
-- Name: ratings ratings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ratings
    ADD CONSTRAINT ratings_pkey PRIMARY KEY (id);


--
-- Name: ratings ratings_trip_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ratings
    ADD CONSTRAINT ratings_trip_id_key UNIQUE (trip_id);


--
-- Name: road_closures road_closures_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_closures
    ADD CONSTRAINT road_closures_pkey PRIMARY KEY (id);


--
-- Name: road_edges road_edges_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_edges
    ADD CONSTRAINT road_edges_pkey PRIMARY KEY (id);


--
-- Name: road_nodes road_nodes_osm_node_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_nodes
    ADD CONSTRAINT road_nodes_osm_node_id_key UNIQUE (osm_node_id);


--
-- Name: road_nodes road_nodes_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_nodes
    ADD CONSTRAINT road_nodes_pkey PRIMARY KEY (id);


--
-- Name: road_traffic road_traffic_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_traffic
    ADD CONSTRAINT road_traffic_pkey PRIMARY KEY (id);


--
-- Name: route_nodes route_nodes_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.route_nodes
    ADD CONSTRAINT route_nodes_pkey PRIMARY KEY (id);


--
-- Name: routes routes_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.routes
    ADD CONSTRAINT routes_pkey PRIMARY KEY (id);


--
-- Name: simulation_metrics simulation_metrics_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.simulation_metrics
    ADD CONSTRAINT simulation_metrics_pkey PRIMARY KEY (id);


--
-- Name: simulation_runs simulation_runs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.simulation_runs
    ADD CONSTRAINT simulation_runs_pkey PRIMARY KEY (id);


--
-- Name: system_settings system_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.system_settings
    ADD CONSTRAINT system_settings_pkey PRIMARY KEY (key);


--
-- Name: tariffs tariffs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tariffs
    ADD CONSTRAINT tariffs_pkey PRIMARY KEY (id);


--
-- Name: traffic_snapshots traffic_snapshots_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.traffic_snapshots
    ADD CONSTRAINT traffic_snapshots_pkey PRIMARY KEY (id);


--
-- Name: trips trips_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.trips
    ADD CONSTRAINT trips_pkey PRIMARY KEY (id);


--
-- Name: address_catalog uq_address_catalog_osm; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.address_catalog
    ADD CONSTRAINT uq_address_catalog_osm UNIQUE (osm_type, osm_id);


--
-- Name: dispatch_candidates uq_dc_run_driver; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dispatch_candidates
    ADD CONSTRAINT uq_dc_run_driver UNIQUE (dispatch_run_id, driver_id);


--
-- Name: dispatch_runs uq_dr_order_run; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dispatch_runs
    ADD CONSTRAINT uq_dr_order_run UNIQUE (order_id, run_number);


--
-- Name: rating_details uq_rd_factor; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rating_details
    ADD CONSTRAINT uq_rd_factor UNIQUE (rating_id, factor_id);


--
-- Name: road_traffic uq_rt_snapshot_edge; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_traffic
    ADD CONSTRAINT uq_rt_snapshot_edge UNIQUE (snapshot_id, road_edge_id);


--
-- Name: simulation_metrics uq_sim_metric; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.simulation_metrics
    ADD CONSTRAINT uq_sim_metric UNIQUE (simulation_run_id, metric_name);


--
-- Name: users users_email_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_email_key UNIQUE (email);


--
-- Name: users users_phone_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_phone_key UNIQUE (phone);


--
-- Name: users users_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (id);


--
-- Name: vehicle_change_history vehicle_change_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_change_history
    ADD CONSTRAINT vehicle_change_history_pkey PRIMARY KEY (id);


--
-- Name: vehicles vehicles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicles
    ADD CONSTRAINT vehicles_pkey PRIMARY KEY (id);


--
-- Name: vehicles vehicles_plate_number_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicles
    ADD CONSTRAINT vehicles_plate_number_key UNIQUE (plate_number);


--
-- Name: ix_address_catalog_name_prefix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_address_catalog_name_prefix ON public.address_catalog USING btree (lower(display_name) text_pattern_ops);


--
-- Name: ix_address_catalog_street_prefix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_address_catalog_street_prefix ON public.address_catalog USING btree (lower(street) text_pattern_ops);


--
-- Name: ix_compl_driver; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_compl_driver ON public.complaints USING btree (driver_id, created_at);


--
-- Name: ix_compl_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_compl_status ON public.complaints USING btree (status);


--
-- Name: ix_dc_driver; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_dc_driver ON public.dispatch_candidates USING btree (driver_id);


--
-- Name: ix_dl_driver_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_dl_driver_time ON public.driver_locations USING btree (driver_id, recorded_at DESC);


--
-- Name: ix_dl_simulation; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_dl_simulation ON public.driver_locations USING btree (simulation_run_id);


--
-- Name: ix_dr_batch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_dr_batch ON public.dispatch_runs USING btree (batch_key);


--
-- Name: ix_dr_driver; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_dr_driver ON public.dispatch_runs USING btree (selected_driver_id);


--
-- Name: ix_dr_order; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_dr_order ON public.dispatch_runs USING btree (order_id);


--
-- Name: ix_dsh_driver; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_dsh_driver ON public.driver_status_history USING btree (driver_id, changed_at DESC);


--
-- Name: ix_orders_passenger; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_orders_passenger ON public.orders USING btree (passenger_id, created_at DESC);


--
-- Name: ix_orders_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_orders_status ON public.orders USING btree (status);


--
-- Name: ix_osh_order; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_osh_order ON public.order_status_history USING btree (order_id, changed_at);


--
-- Name: ix_payments_order; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_payments_order ON public.payments USING btree (order_id);


--
-- Name: ix_ratings_driver; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_ratings_driver ON public.ratings USING btree (driver_id);


--
-- Name: ix_rc_edge; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_rc_edge ON public.road_closures USING btree (road_edge_id, starts_at);


--
-- Name: ix_rd_factor; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_rd_factor ON public.rating_details USING btree (factor_id);


--
-- Name: ix_rd_rating; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_rd_rating ON public.rating_details USING btree (rating_id);


--
-- Name: ix_re_source; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_re_source ON public.road_edges USING btree (source_node_id);


--
-- Name: ix_re_target; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_re_target ON public.road_edges USING btree (target_node_id);


--
-- Name: ix_re_way; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_re_way ON public.road_edges USING btree (osm_way_id);


--
-- Name: ix_rn_coords; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_rn_coords ON public.road_nodes USING btree (latitude, longitude);


--
-- Name: ix_route_nodes_edge; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_route_nodes_edge ON public.route_nodes USING btree (road_edge_id);


--
-- Name: ix_route_nodes_node; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_route_nodes_node ON public.route_nodes USING btree (node_id);


--
-- Name: ix_routes_order; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_routes_order ON public.routes USING btree (order_id);


--
-- Name: ix_rt_edge; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_rt_edge ON public.road_traffic USING btree (road_edge_id);


--
-- Name: ix_sim_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_sim_user ON public.simulation_runs USING btree (started_by_user_id);


--
-- Name: ix_trips_driver; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_trips_driver ON public.trips USING btree (driver_id);


--
-- Name: ix_trips_order; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_trips_order ON public.trips USING btree (order_id);


--
-- Name: ix_trips_vehicle; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_trips_vehicle ON public.trips USING btree (vehicle_id);


--
-- Name: ix_ts_captured; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_ts_captured ON public.traffic_snapshots USING btree (captured_at);


--
-- Name: ix_vch_driver; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_vch_driver ON public.vehicle_change_history USING btree (driver_id, changed_at DESC);


--
-- Name: ix_vehicles_driver; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_vehicles_driver ON public.vehicles USING btree (driver_id);


--
-- Name: uq_dc_one_selected; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_dc_one_selected ON public.dispatch_candidates USING btree (dispatch_run_id) WHERE (is_selected = true);


--
-- Name: uq_payment_paid_order; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_payment_paid_order ON public.payments USING btree (order_id) WHERE ((status)::text = 'PAID'::text);


--
-- Name: uq_route_nodes_seq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_route_nodes_seq ON public.route_nodes USING btree (route_id, sequence_number);


--
-- Name: uq_route_selected; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_route_selected ON public.routes USING btree (order_id, route_type) WHERE ((status)::text = 'SELECTED'::text);


--
-- Name: uq_tariff_current; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_tariff_current ON public.tariffs USING btree (code) WHERE ((active = true) AND (valid_until IS NULL));


--
-- Name: uq_trip_active_driver; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_trip_active_driver ON public.trips USING btree (driver_id) WHERE ((status)::text = ANY ((ARRAY['CREATED'::character varying, 'IN_PROGRESS'::character varying])::text[]));


--
-- Name: uq_trip_order_live; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_trip_order_live ON public.trips USING btree (order_id) WHERE ((status)::text = ANY ((ARRAY['CREATED'::character varying, 'IN_PROGRESS'::character varying, 'COMPLETED'::character varying])::text[]));


--
-- Name: uq_vehicle_active_driver; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_vehicle_active_driver ON public.vehicles USING btree (driver_id) WHERE (active = true);


--
-- Name: complaints trg_complaints_before; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_complaints_before BEFORE INSERT ON public.complaints FOR EACH ROW EXECUTE FUNCTION public.fn_complaints_before();


--
-- Name: dispatch_runs trg_dispatch_runs_after_ins; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_dispatch_runs_after_ins AFTER INSERT ON public.dispatch_runs FOR EACH ROW EXECUTE FUNCTION public.fn_dispatch_runs_after();


--
-- Name: dispatch_runs trg_dispatch_runs_after_upd; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_dispatch_runs_after_upd AFTER UPDATE OF status ON public.dispatch_runs FOR EACH ROW EXECUTE FUNCTION public.fn_dispatch_runs_after();


--
-- Name: driver_profiles trg_driver_profiles_before; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_driver_profiles_before BEFORE INSERT OR UPDATE ON public.driver_profiles FOR EACH ROW EXECUTE FUNCTION public.fn_driver_profiles_before();


--
-- Name: driver_profiles trg_driver_status_ins; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_driver_status_ins AFTER INSERT ON public.driver_profiles FOR EACH ROW EXECUTE FUNCTION public.fn_driver_status_log();


--
-- Name: driver_profiles trg_driver_status_upd; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_driver_status_upd AFTER UPDATE OF status ON public.driver_profiles FOR EACH ROW WHEN (((old.status)::text IS DISTINCT FROM (new.status)::text)) EXECUTE FUNCTION public.fn_driver_status_log();


--
-- Name: orders trg_orders_after_ins; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_orders_after_ins AFTER INSERT ON public.orders FOR EACH ROW EXECUTE FUNCTION public.fn_orders_after();


--
-- Name: orders trg_orders_after_upd; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_orders_after_upd AFTER UPDATE OF status ON public.orders FOR EACH ROW WHEN (((old.status)::text IS DISTINCT FROM (new.status)::text)) EXECUTE FUNCTION public.fn_orders_after();


--
-- Name: orders trg_orders_before; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_orders_before BEFORE INSERT OR UPDATE ON public.orders FOR EACH ROW EXECUTE FUNCTION public.fn_orders_before();


--
-- Name: rating_details trg_rating_details_after; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_rating_details_after AFTER INSERT OR DELETE OR UPDATE ON public.rating_details FOR EACH ROW EXECUTE FUNCTION public.fn_rating_details_after();


--
-- Name: rating_details trg_rating_details_before; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_rating_details_before BEFORE INSERT ON public.rating_details FOR EACH ROW EXECUTE FUNCTION public.fn_rating_details_before();


--
-- Name: ratings trg_ratings_after; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_ratings_after AFTER INSERT OR DELETE OR UPDATE OF overall_score ON public.ratings FOR EACH ROW EXECUTE FUNCTION public.fn_ratings_after();


--
-- Name: ratings trg_ratings_before; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_ratings_before BEFORE INSERT ON public.ratings FOR EACH ROW EXECUTE FUNCTION public.fn_ratings_before();


--
-- Name: route_nodes trg_route_nodes_before; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_route_nodes_before BEFORE INSERT OR UPDATE ON public.route_nodes FOR EACH ROW EXECUTE FUNCTION public.fn_route_nodes_before();


--
-- Name: trips trg_trips_after; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_trips_after AFTER UPDATE OF status ON public.trips FOR EACH ROW WHEN (((old.status)::text IS DISTINCT FROM (new.status)::text)) EXECUTE FUNCTION public.fn_trips_after();


--
-- Name: trips trg_trips_after_ins; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_trips_after_ins AFTER INSERT ON public.trips FOR EACH ROW EXECUTE FUNCTION public.fn_trips_after_ins();


--
-- Name: trips trg_trips_before; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_trips_before BEFORE INSERT OR UPDATE ON public.trips FOR EACH ROW EXECUTE FUNCTION public.fn_trips_before();


--
-- Name: vehicle_change_history trg_vehicle_change_after; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_vehicle_change_after AFTER INSERT ON public.vehicle_change_history FOR EACH ROW EXECUTE FUNCTION public.fn_vehicle_change_after();


--
-- Name: vehicle_change_history trg_vehicle_change_before; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_vehicle_change_before BEFORE INSERT ON public.vehicle_change_history FOR EACH ROW EXECUTE FUNCTION public.fn_vehicle_change_before();


--
-- Name: complaints complaints_driver_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.complaints
    ADD CONSTRAINT complaints_driver_id_fkey FOREIGN KEY (driver_id) REFERENCES public.driver_profiles(id);


--
-- Name: complaints complaints_passenger_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.complaints
    ADD CONSTRAINT complaints_passenger_id_fkey FOREIGN KEY (passenger_id) REFERENCES public.users(id);


--
-- Name: complaints complaints_trip_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.complaints
    ADD CONSTRAINT complaints_trip_id_fkey FOREIGN KEY (trip_id) REFERENCES public.trips(id);


--
-- Name: dispatch_candidates dispatch_candidates_dispatch_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dispatch_candidates
    ADD CONSTRAINT dispatch_candidates_dispatch_run_id_fkey FOREIGN KEY (dispatch_run_id) REFERENCES public.dispatch_runs(id) ON DELETE CASCADE;


--
-- Name: dispatch_candidates dispatch_candidates_driver_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dispatch_candidates
    ADD CONSTRAINT dispatch_candidates_driver_id_fkey FOREIGN KEY (driver_id) REFERENCES public.driver_profiles(id);


--
-- Name: dispatch_runs dispatch_runs_order_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dispatch_runs
    ADD CONSTRAINT dispatch_runs_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id);


--
-- Name: dispatch_runs dispatch_runs_selected_driver_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dispatch_runs
    ADD CONSTRAINT dispatch_runs_selected_driver_id_fkey FOREIGN KEY (selected_driver_id) REFERENCES public.driver_profiles(id);


--
-- Name: driver_locations driver_locations_driver_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_locations
    ADD CONSTRAINT driver_locations_driver_id_fkey FOREIGN KEY (driver_id) REFERENCES public.driver_profiles(id);


--
-- Name: driver_locations driver_locations_simulation_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_locations
    ADD CONSTRAINT driver_locations_simulation_run_id_fkey FOREIGN KEY (simulation_run_id) REFERENCES public.simulation_runs(id);


--
-- Name: driver_profiles driver_profiles_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_profiles
    ADD CONSTRAINT driver_profiles_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: driver_status_history driver_status_history_changed_by_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_status_history
    ADD CONSTRAINT driver_status_history_changed_by_user_id_fkey FOREIGN KEY (changed_by_user_id) REFERENCES public.users(id);


--
-- Name: driver_status_history driver_status_history_driver_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.driver_status_history
    ADD CONSTRAINT driver_status_history_driver_id_fkey FOREIGN KEY (driver_id) REFERENCES public.driver_profiles(id);


--
-- Name: order_status_history order_status_history_changed_by_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.order_status_history
    ADD CONSTRAINT order_status_history_changed_by_user_id_fkey FOREIGN KEY (changed_by_user_id) REFERENCES public.users(id);


--
-- Name: order_status_history order_status_history_order_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.order_status_history
    ADD CONSTRAINT order_status_history_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id);


--
-- Name: orders orders_passenger_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT orders_passenger_id_fkey FOREIGN KEY (passenger_id) REFERENCES public.users(id);


--
-- Name: orders orders_tariff_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT orders_tariff_id_fkey FOREIGN KEY (tariff_id) REFERENCES public.tariffs(id);


--
-- Name: payments payments_order_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payments
    ADD CONSTRAINT payments_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id);


--
-- Name: rating_details rating_details_factor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rating_details
    ADD CONSTRAINT rating_details_factor_id_fkey FOREIGN KEY (factor_id) REFERENCES public.rating_factors(id);


--
-- Name: rating_details rating_details_rating_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.rating_details
    ADD CONSTRAINT rating_details_rating_id_fkey FOREIGN KEY (rating_id) REFERENCES public.ratings(id) ON DELETE CASCADE;


--
-- Name: ratings ratings_driver_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ratings
    ADD CONSTRAINT ratings_driver_id_fkey FOREIGN KEY (driver_id) REFERENCES public.driver_profiles(id);


--
-- Name: ratings ratings_passenger_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ratings
    ADD CONSTRAINT ratings_passenger_id_fkey FOREIGN KEY (passenger_id) REFERENCES public.users(id);


--
-- Name: ratings ratings_trip_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ratings
    ADD CONSTRAINT ratings_trip_id_fkey FOREIGN KEY (trip_id) REFERENCES public.trips(id);


--
-- Name: road_closures road_closures_created_by_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_closures
    ADD CONSTRAINT road_closures_created_by_user_id_fkey FOREIGN KEY (created_by_user_id) REFERENCES public.users(id);


--
-- Name: road_closures road_closures_road_edge_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_closures
    ADD CONSTRAINT road_closures_road_edge_id_fkey FOREIGN KEY (road_edge_id) REFERENCES public.road_edges(id);


--
-- Name: road_edges road_edges_source_node_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_edges
    ADD CONSTRAINT road_edges_source_node_id_fkey FOREIGN KEY (source_node_id) REFERENCES public.road_nodes(id);


--
-- Name: road_edges road_edges_target_node_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_edges
    ADD CONSTRAINT road_edges_target_node_id_fkey FOREIGN KEY (target_node_id) REFERENCES public.road_nodes(id);


--
-- Name: road_traffic road_traffic_road_edge_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_traffic
    ADD CONSTRAINT road_traffic_road_edge_id_fkey FOREIGN KEY (road_edge_id) REFERENCES public.road_edges(id);


--
-- Name: road_traffic road_traffic_snapshot_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.road_traffic
    ADD CONSTRAINT road_traffic_snapshot_id_fkey FOREIGN KEY (snapshot_id) REFERENCES public.traffic_snapshots(id) ON DELETE CASCADE;


--
-- Name: route_nodes route_nodes_node_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.route_nodes
    ADD CONSTRAINT route_nodes_node_id_fkey FOREIGN KEY (node_id) REFERENCES public.road_nodes(id);


--
-- Name: route_nodes route_nodes_road_edge_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.route_nodes
    ADD CONSTRAINT route_nodes_road_edge_id_fkey FOREIGN KEY (road_edge_id) REFERENCES public.road_edges(id);


--
-- Name: route_nodes route_nodes_route_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.route_nodes
    ADD CONSTRAINT route_nodes_route_id_fkey FOREIGN KEY (route_id) REFERENCES public.routes(id) ON DELETE CASCADE;


--
-- Name: routes routes_end_node_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.routes
    ADD CONSTRAINT routes_end_node_id_fkey FOREIGN KEY (end_node_id) REFERENCES public.road_nodes(id);


--
-- Name: routes routes_order_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.routes
    ADD CONSTRAINT routes_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id);


--
-- Name: routes routes_start_node_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.routes
    ADD CONSTRAINT routes_start_node_id_fkey FOREIGN KEY (start_node_id) REFERENCES public.road_nodes(id);


--
-- Name: routes routes_traffic_snapshot_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.routes
    ADD CONSTRAINT routes_traffic_snapshot_id_fkey FOREIGN KEY (traffic_snapshot_id) REFERENCES public.traffic_snapshots(id);


--
-- Name: simulation_metrics simulation_metrics_simulation_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.simulation_metrics
    ADD CONSTRAINT simulation_metrics_simulation_run_id_fkey FOREIGN KEY (simulation_run_id) REFERENCES public.simulation_runs(id) ON DELETE CASCADE;


--
-- Name: simulation_runs simulation_runs_started_by_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.simulation_runs
    ADD CONSTRAINT simulation_runs_started_by_user_id_fkey FOREIGN KEY (started_by_user_id) REFERENCES public.users(id);


--
-- Name: trips trips_driver_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.trips
    ADD CONSTRAINT trips_driver_id_fkey FOREIGN KEY (driver_id) REFERENCES public.driver_profiles(id);


--
-- Name: trips trips_order_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.trips
    ADD CONSTRAINT trips_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id);


--
-- Name: trips trips_vehicle_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.trips
    ADD CONSTRAINT trips_vehicle_id_fkey FOREIGN KEY (vehicle_id) REFERENCES public.vehicles(id);


--
-- Name: vehicle_change_history vehicle_change_history_driver_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_change_history
    ADD CONSTRAINT vehicle_change_history_driver_id_fkey FOREIGN KEY (driver_id) REFERENCES public.driver_profiles(id);


--
-- Name: vehicle_change_history vehicle_change_history_new_vehicle_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_change_history
    ADD CONSTRAINT vehicle_change_history_new_vehicle_id_fkey FOREIGN KEY (new_vehicle_id) REFERENCES public.vehicles(id);


--
-- Name: vehicle_change_history vehicle_change_history_old_vehicle_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_change_history
    ADD CONSTRAINT vehicle_change_history_old_vehicle_id_fkey FOREIGN KEY (old_vehicle_id) REFERENCES public.vehicles(id);


--
-- Name: vehicles vehicles_driver_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicles
    ADD CONSTRAINT vehicles_driver_id_fkey FOREIGN KEY (driver_id) REFERENCES public.driver_profiles(id);


--
-- PostgreSQL database dump complete
--

\unrestrict wTK77XVbG1i9MH4GK23R5gznicUgksdf2n2dZkQ7LoBHpH6p8agPB51aI4cVWSe

