# Smart Taxi ADMIN API contract baseline

All routes below are under `/api/admin/**` and require an authenticated JWT with
role `ADMIN`. Existing login remains `POST /api/auth/login`; the admin client
continues to send the returned token as `Authorization: Bearer <token>`.

## Shared list contract

Future list routes may accept `search`, `status`, `from`, `to`, `page`, and
`size` where the filter applies. `from` and `to` use ISO-8601 instants; pages
are zero-based and `size` is limited to 1–100. Responses use
`AdminPageResponse<T>` (`items`, `page`, `size`, `totalElements`, `totalPages`).
Each endpoint must whitelist searchable/sortable fields in the backend; raw SQL
identifiers must never come from query parameters.

## Section routes

| Section | Route root | Contract status |
|---|---|---|
| Dashboard | `GET /api/admin/dashboard/summary` | Read-only aggregate response; revenue is explicitly unavailable until payment semantics are confirmed |
| Drivers | `/api/admin/drivers` | Existing `GET` list and `POST` create; response compatibility is covered by tests |
| Passengers | `GET /api/admin/passengers`, `GET /api/admin/passengers/{id}` | Read-only paginated list/search and passenger card |
| Orders | `GET /api/admin/orders`, `GET /api/admin/orders/{id}` | Read-only paginated list, search, status filter, and order details; transitions remain server-controlled |
| Tariffs | `GET /api/admin/tariffs`, `GET /api/admin/tariffs/options`, `POST /api/admin/tariffs`, `PUT /api/admin/tariffs/{id}`, `PATCH /api/admin/tariffs/{id}/active` | PostgreSQL-backed versions, DB-derived choices, validated create/edit/active state |
| Analytics | `GET /api/admin/analytics/summary` | Read-only daily order aggregates, maximum 366 days |
| Complaints | `GET /api/admin/complaints` | Read-only paginated metadata list; no moderation actions |
| Settings | `GET /api/admin/settings`, `GET /api/admin/settings/system` | Key identifiers only plus backend/database readiness and application version |
| Traffic | `GET /api/admin/traffic/summary`, `GET /api/admin/traffic/segments`, `GET /api/admin/traffic/events`, `POST /api/admin/traffic/events`, `PUT /api/admin/traffic/events/{id}`, `PATCH /api/admin/traffic/events/{id}/enabled`, `GET /api/admin/traffic/events/{id}/history`, `PUT /api/admin/traffic/scenario`, `GET /api/admin/traffic/simulations`, `GET /api/admin/traffic/simulations/{id}/vehicles` | ADMIN-only management, history, scenario controls and simulation-run views; event changes require the separately reviewed migration |
| Road graph | `POST /api/admin/routing/load` | Admin-only manual retry; startup loading remains automatic |
| Geocoding | `GET /api/geocoding/reverse?lat=&lon=`, `GET /api/geocoding/search?q=` | Authenticated; real OSM address results, bounded in-memory cache and server-wide request throttling |

The passenger map route `GET /api/drivers` requires the `PASSENGER` role and
returns only driver id, current coordinates, and availability status. It never
returns names, phone numbers, vehicle details, or plate numbers.

Domain-specific response fields are intentionally finalized alongside each
section after mapping them to the audited PostgreSQL columns and trigger rules.
This avoids introducing guessed database fields or exposing credentials,
password hashes, or JWTs in shared DTOs.

The dashboard response is `AdminDashboardSummary`: passenger and driver counts,
active driver count, order count, completed and cancelled trip counts, new and
in-review complaint counts, and revenue availability metadata. Active drivers
currently include `AVAILABLE`, `OFFERED`, `BUSY`, and `ON_BREAK`. Revenue is
nullable and is not inferred from trip fares or payment rows until amount,
settlement, refund, and trip-link semantics are confirmed.

The passenger list accepts `search`, `page`, and `size` and returns
`AdminPageResponse<AdminPassengerSummary>`. Search covers name, phone, and email.
The card endpoint returns the same allowlisted fields (`id`, `fullName`,
`phone`, `email`, `registeredAt`); password hashes and authentication data are
never selected or returned.

The order list accepts `search`, `status`, `page`, and `size`, and returns
`AdminPageResponse<AdminOrderSummary>`. The detail route returns
`AdminOrderDetails`. Both are read-only; the administrator UI does not perform
order status transitions.

Tariffs are returned from the existing PostgreSQL-backed `tariffs` repository,
including inactive and historical versions. Creation and activation rely on
the database's existing constraints. Editing an unused tariff updates its row;
editing a current tariff already referenced by orders closes its validity
interval and creates a new version with the same code, preserving the historical
fare values referenced by old orders. Historical versions cannot be reactivated.
No tariff version is deleted. `GET /options` derives vehicle classes,
dispatch modes, and currencies from existing tariff rows.
Analytics groups orders by `orders.created_at` and counts order statuses for an
inclusive date range, bounded to 366 days. It does not calculate payment
revenue. The complaints list uses only fields confirmed by the current code and
catalog evidence (`id`, `driver_id`, `status`, `created_at`); complaint text and
reporter data are omitted pending confirmation of the table definition.
Settings returns only `system_settings.key`; values are intentionally not read
until an explicit non-sensitive allowlist is confirmed. The system information
route runs a safe `SELECT 1` readiness check and returns only status labels and
the application version.

Geocoding uses the OpenStreetMap Foundation's public Nominatim endpoint by
default. The backend identifies itself with `SMARTTAXI_GEOCODING_USER_AGENT`,
serializes uncached requests to at most one per 1.1 seconds, caches results in
memory, and returns an error instead of fabricating an address. Map views show
OpenStreetMap attribution. For public deployments, configure a suitable hosted
provider or self-host Nominatim and observe its terms.

Traffic overlays use public `GET /api/traffic/map?south=&west=&north=&east=&limit=` and return only road geometry and congestion metadata. Routing and driver dispatch consume the same backend traffic service. Fresh `road_traffic` observations are used as effective speeds; their derived coefficient is not applied a second time. Simulation routing uses its own virtual time and scenario, while manual event schedules apply to both live and simulated routes. See `smarttaxi-backend/TRAFFIC.md` for the model and the migration prerequisite.
