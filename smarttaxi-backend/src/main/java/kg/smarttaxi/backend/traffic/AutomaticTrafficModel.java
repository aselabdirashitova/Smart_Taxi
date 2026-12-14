package kg.smarttaxi.backend.traffic;

import kg.smarttaxi.common.routing.RoadEdge;
import kg.smarttaxi.common.routing.RoadGraph;
import kg.smarttaxi.common.routing.RoadNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.*;
import java.util.Arrays;
import java.util.Locale;

/**
 * Модель загруженности ПО УЧАСТКАМ. Значения по умолчанию — демонстрационные допущения, не измерения.
 * Коэффициент зависит от времени/дня недели (окна из настроек), направления относительно центра города
 * (утром — в центр, вечером — из центра), класса дороги, коридора по названию и локального «шума»,
 * общего у соседних участков одной улицы. Час пик НЕ делает все дороги сильно загруженными.
 */
@Component
public class AutomaticTrafficModel {
    private final double free, moderate, heavy, severe, veryHeavy;
    private final int growthMorningStart, morningStart, morningEnd, dayStart, dayEnd,
            growthEveningStart, growthEveningEnd, eveningStart, eveningEnd;
    private final String[] corridorNames;
    private static boolean isNorthSouth(String s){return s.contains("абдрахман")||s.contains("abdrakhman")||s.contains("манас")||s.contains("manas");}
    // Поля, а не параметры конструктора: сигнатура конструктора не меняется, тесты не ломаются.
    @Value("${smarttaxi.traffic.center-lat:42.8746}") private double centerLat = 42.8746;
    @Value("${smarttaxi.traffic.center-lon:74.5698}") private double centerLon = 74.5698;
    @Value("${smarttaxi.traffic.corridor-sensitivity:0.6}") private double corridorBonus = 0.6;

    public AutomaticTrafficModel(
            @Value("${smarttaxi.traffic.coefficients.free:1.0}") double free,
            @Value("${smarttaxi.traffic.coefficients.moderate:1.2}") double moderate,
            @Value("${smarttaxi.traffic.coefficients.heavy:1.4}") double heavy,
            @Value("${smarttaxi.traffic.coefficients.severe:1.7}") double severe,
            @Value("${smarttaxi.traffic.coefficients.very-heavy:2.0}") double veryHeavy,
            @Value("${smarttaxi.traffic.hours.growth-morning-start:6}") int growthMorningStart,
            @Value("${smarttaxi.traffic.hours.morning-start:7}") int morningStart,
            @Value("${smarttaxi.traffic.hours.morning-end:9}") int morningEnd,
            @Value("${smarttaxi.traffic.hours.day-start:11}") int dayStart,
            @Value("${smarttaxi.traffic.hours.day-end:16}") int dayEnd,
            @Value("${smarttaxi.traffic.hours.growth-evening-start:16}") int growthEveningStart,
            @Value("${smarttaxi.traffic.hours.growth-evening-end:18}") int growthEveningEnd,
            @Value("${smarttaxi.traffic.hours.evening-start:18}") int eveningStart,
            @Value("${smarttaxi.traffic.hours.evening-end:20}") int eveningEnd,
            @Value("${smarttaxi.traffic.corridors:чуй,chui,чүй,жибек,zhibek,абдрахман,abdrakhman,манас,manas,молодой гвардии,molodoy gvardii,ахунба,akhunba}") String corridors) {
        if (!(free > 0 && free <= moderate && moderate <= heavy && heavy <= severe
                && severe <= veryHeavy && veryHeavy <= 4.0)) throw new IllegalArgumentException("Traffic coefficients must be positive and ordered");
        if (growthMorningStart < 0 || growthMorningStart >= morningStart || morningStart >= morningEnd
                || morningEnd > dayStart || dayStart >= dayEnd || dayEnd > growthEveningStart
                || growthEveningStart > growthEveningEnd || growthEveningEnd > eveningStart
                || eveningStart >= eveningEnd || eveningEnd > 23) throw new IllegalArgumentException("Traffic hour windows overlap or are out of order");
        this.free=free; this.moderate=moderate; this.heavy=heavy; this.severe=severe; this.veryHeavy=veryHeavy;
        this.growthMorningStart=growthMorningStart; this.morningStart=morningStart; this.morningEnd=morningEnd;
        this.dayStart=dayStart; this.dayEnd=dayEnd; this.growthEveningStart=growthEveningStart;
        this.growthEveningEnd=growthEveningEnd; this.eveningStart=eveningStart; this.eveningEnd=eveningEnd;
        this.corridorNames=Arrays.stream(corridors.split(",")).map(AutomaticTrafficModel::normalize).filter(s->!s.isBlank()).toArray(String[]::new);
    }

    public double coefficient(RoadGraph graph,RoadEdge edge,Instant at,TrafficScenario scenario) {
        ZonedDateTime local=at.atZone(TrafficService.BISHKEK);
        boolean weekend=local.getDayOfWeek()==DayOfWeek.SATURDAY||local.getDayOfWeek()==DayOfWeek.SUNDAY;
        int hour=switch(scenario) { case MORNING_PEAK->8; case DAYTIME->13; case EVENING_PEAK->19; case WEEKEND->13; case NORMAL_WEEKDAY->12; default->local.getHour(); };
        if(scenario==TrafficScenario.WEEKEND) weekend=true;
        else if(scenario!=TrafficScenario.AUTO) weekend=false;

        double demand=demand(hour,weekend,scenario);
        if(demand<=0) return free;

        RoadNode from=graph.getNode(edge.fromNodeId()),to=graph.getNode(edge.toNodeId());
        String name=normalize(edge.roadName());
        boolean corridor=false;
        for(String c:corridorNames) if(name.contains(c)){corridor=true;break;}

        // Доля потока «по часу пик» для этого направления: утром — в центр, вечером — из центра.

        double flow=from==null||to==null?0:flowTowardCenter(from,to); // +1 в центр, -1 из центра
        boolean morningHours=hour>=growthMorningStart&&hour<morningEnd;
        boolean eveningHours=hour>=growthEveningStart&&hour<eveningEnd;
        String dir=direction(graph,edge);
        double share;
        if(corridor&&isNorthSouth(name)&&(morningHours||eveningHours)) {
            // Правило проекта для северо-южных коридоров: утром на север, вечером на юг.
            share=(morningHours&&"NORTHBOUND".equals(dir))||(eveningHours&&"SOUTHBOUND".equals(dir))?1.0:0.0;
        } else if(morningHours) share=(1+flow)/2;
        else if(eveningHours) share=(1-flow)/2;
        else share=0.5;
        double directionFactor=0.35+0.65*share;

        double sensitivity=Math.min(1.2,classSensitivity(edge.roadType())+(corridor?corridorBonus:0));

        // Локальный шум: общий для соседних участков одной улицы (ячейка ~300 м + название), плюс собственный.
        long bucket=local.toLocalDate().toEpochDay()*24+local.getHour();
        double midLat=from==null||to==null?0:(from.latitude()+to.latitude())/2;
        double midLon=from==null||to==null?0:(from.longitude()+to.longitude())/2;
        long cell=Math.round(midLat/0.003)*100_003L+Math.round(midLon/0.003);
        double localPart=unit(mix(cell,name.hashCode(),bucket));
        double ownPart=unit(mix(edge.osmWayId()*31+edge.fromNodeId(),edge.toNodeId(),bucket));
        double noise=0.55+0.9*(0.7*localPart+0.3*ownPart); // 0.55..1.45

        double load=demand*directionFactor*sensitivity*noise;
        double value;
        if(load<0.25) value=free;
        else if(load<0.45) value=moderate;
        else if(load<0.70) value=heavy;
        else if(load<0.90) value=severe;
        else value=veryHeavy;
        return Math.max(free,Math.min(veryHeavy,value));
    }

    /** Общая «потребность» по времени. 0 — ночь, 1 — пик. HEAVY_TRAFFIC — стресс-сценарий, но по-прежнему только по чувствительным дорогам. */
    private double demand(int hour,boolean weekend,TrafficScenario scenario) {
        if(scenario==TrafficScenario.HEAVY_TRAFFIC) return 1.0;
        if(weekend) return hour>=dayStart&&hour<eveningEnd?0.3:0;
        if((hour>=morningStart&&hour<morningEnd)||(hour>=eveningStart&&hour<eveningEnd)) return 1.0;
        if((hour>=growthMorningStart&&hour<morningStart)||(hour>=growthEveningStart&&hour<growthEveningEnd)) return 0.5;
        if(hour>=dayStart&&hour<dayEnd) return 0.25;
        if((hour>=morningEnd&&hour<dayStart)||(hour>=eveningEnd&&hour<23)) return 0.2;
        return 0;
    }

    private static double classSensitivity(String type) {
        String t=type==null?"":type.toLowerCase(Locale.ROOT);
        if(t.startsWith("motorway")||t.startsWith("trunk")||t.startsWith("primary")) return 0.8;
        if(t.startsWith("secondary")) return 0.55;
        if(t.startsWith("tertiary")) return 0.35;
        return 0.2; // residential, service, unclassified и т.п.
    }

    private double flowTowardCenter(RoadNode from,RoadNode to) {
        double midLat=(from.latitude()+to.latitude())/2,midLon=(from.longitude()+to.longitude())/2;
        double k=Math.cos(Math.toRadians(midLat));
        double ex=(to.longitude()-from.longitude())*k,ey=to.latitude()-from.latitude();
        double cx=(centerLon-midLon)*k,cy=centerLat-midLat;
        double n=Math.hypot(ex,ey)*Math.hypot(cx,cy);
        return n==0?0:(ex*cx+ey*cy)/n;
    }

    private static long mix(long a,long b,long c) {
        long x=a*0x9E3779B97F4A7C15L^Long.rotateLeft(b*0xC2B2AE3D27D4EB4FL,21)^Long.rotateLeft(c*0x165667B19E3779F9L,42);
        x^=x>>>30; x*=0xBF58476D1CE4E5B9L; x^=x>>>27; x*=0x94D049BB133111EBL; x^=x>>>31;
        return x;
    }
    private static double unit(long x){return (x>>>11)*(1.0/(1L<<53));}

    public static String direction(RoadGraph graph,RoadEdge edge) {
        RoadNode from=graph.getNode(edge.fromNodeId()),to=graph.getNode(edge.toNodeId());
        if(from==null||to==null)return "UNKNOWN";
        double lat=to.latitude()-from.latitude(),lon=to.longitude()-from.longitude();
        if(Math.abs(lat)>=Math.abs(lon))return lat>=0?"NORTHBOUND":"SOUTHBOUND";
        return lon>=0?"EASTBOUND":"WESTBOUND";
    }
    private static String normalize(String value){return value==null?"":value.toLowerCase(Locale.ROOT).replace('ё','е').trim();}
}