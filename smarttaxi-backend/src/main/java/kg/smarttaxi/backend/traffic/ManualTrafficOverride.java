package kg.smarttaxi.backend.traffic;

import java.time.Instant;

record ManualTrafficOverride(long eventId,int priority,Instant createdAt,
                             Instant startsAt,Instant endsAt,TrafficEdgeState state) { }
