package kg.smarttaxi.common.traffic;

import java.time.Instant;

public record TrafficEventHistory(long id, long eventId, long actorUserId,
                                  String action, String beforeData,
                                  String afterData, Instant changedAt) { }
