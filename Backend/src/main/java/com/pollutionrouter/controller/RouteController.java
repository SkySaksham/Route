package com.pollutionrouter.controller;

import com.pollutionrouter.model.PathResult;
import com.pollutionrouter.model.State;
import com.pollutionrouter.service.RoutingEngineService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class RouteController {

    private final RoutingEngineService routingEngine;

    public RouteController(RoutingEngineService routingEngine) {
        this.routingEngine = routingEngine;
    }

    @GetMapping("/route")
    public ResponseEntity<?> getRoute(
            @RequestParam double startLat,
            @RequestParam double startLon,
            @RequestParam double endLat,
            @RequestParam double endLon,
            @RequestParam(defaultValue = "0.0") double extraKm) {

        long sNode = routingEngine.findNearestConnectedNode(startLat, startLon);
        long eNode = routingEngine.findNearestConnectedNode(endLat, endLon);

        if (sNode == -1 || eNode == -1) {
            return ResponseEntity.badRequest().body("{\"error\": \"Could not map coordinates to network nodes\"}");
        }

        try {
            PathResult pathResult = routingEngine.dijkstra(sNode, eNode, extraKm);
            if (pathResult.nodeCount == 0) {
                return ResponseEntity.ok("{\"error\": \"No path found\"}");
            }
            return ResponseEntity.ok(pathResult);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("{\"error\": \"" + e.getMessage() + "\"}");
        }
    }

    @GetMapping("/shortest-route")
    public ResponseEntity<?> getShortestRoute(
            @RequestParam double startLat,
            @RequestParam double startLon,
            @RequestParam double endLat,
            @RequestParam double endLon) {

        long sNode = routingEngine.findNearestConnectedNode(startLat, startLon);
        long eNode = routingEngine.findNearestConnectedNode(endLat, endLon);

        if (sNode == -1 || eNode == -1) {
            return ResponseEntity.badRequest().body("{\"error\": \"Could not map coordinates to network nodes\"}");
        }

        try {
            State shortest = routingEngine.calculateShortestPath(sNode, eNode);
            PathResult computed = routingEngine.reconstructPath(shortest);
            if (computed.nodeCount == 0) {
                return ResponseEntity.ok("{\"error\": \"No path found\"}");
            }
            return ResponseEntity.ok(computed);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("{\"error\": \"" + e.getMessage() + "\"}");
        }
    }
}
