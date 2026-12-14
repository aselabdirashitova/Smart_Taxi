package kg.smarttaxi.common.traffic;

import java.time.Instant;

public record TrafficSimulationRun(long id,String name,String algorithmName,
                                   String status,int driverCount,int orderCount,
                                   String trafficLevel,Instant startedAt,Instant finishedAt) { }
