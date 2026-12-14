package kg.smarttaxi.backend.map;

import kg.smarttaxi.common.routing.NodeSpatialIndex;
import kg.smarttaxi.common.routing.RoadGraph;

/** Готовый к маршрутизации граф вместе с индексом для поиска узлов. */
public record RoadNetwork(RoadGraph graph, NodeSpatialIndex index) {
}
