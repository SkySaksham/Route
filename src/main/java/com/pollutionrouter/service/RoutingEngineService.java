package com.pollutionrouter.service;

import com.pollutionrouter.model.Edge;
import com.pollutionrouter.model.GeoNode;
import com.pollutionrouter.model.PathResult;
import com.pollutionrouter.model.State;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class RoutingEngineService {

    private final GraphService graphService;

    public RoutingEngineService(GraphService graphService) {
        this.graphService = graphService;
    }

    public long findNearestConnectedNode(double lat, double lon) {
        long bestId = -1;
        double bestDist = Double.MAX_VALUE;
        Map<Long, GeoNode> graphNodes = graphService.getGraphNodes();

        for (GeoNode node : graphNodes.values()) {
            if (node.neighbors.isEmpty()) continue;
            double dist = graphService.haversine(lat, lon, node.lat, node.lon);
            if (dist < bestDist) {
                bestDist = dist;
                bestId = node.id;
            }
        }
        return bestId;
    }

    public State calculateShortestPath(long startId, long endId) {
        PriorityQueue<State> pq = new PriorityQueue<>(Comparator.comparingDouble(a -> a.totalDistance));
        Map<Long, Double> bestDist = new HashMap<>();
        Map<Long, GeoNode> graphNodes = graphService.getGraphNodes();

        for (Long nid : graphNodes.keySet()) {
            bestDist.put(nid, Double.MAX_VALUE);
        }
        bestDist.put(startId, 0.0);
        pq.add(new State(startId, 0.0, 0.0, null));

        while (!pq.isEmpty()) {
            State curr = pq.poll();
            if (curr.totalDistance > bestDist.getOrDefault(curr.nodeId, Double.MAX_VALUE)) continue;
            
            if (curr.nodeId == endId) return curr;

            GeoNode node = graphNodes.get(curr.nodeId);
            if (node == null) continue;

            for (Edge edge : node.neighbors) {
                double newDist = curr.totalDistance + edge.distance;
                if (newDist < bestDist.getOrDefault(edge.targetId, Double.MAX_VALUE)) {
                    bestDist.put(edge.targetId, newDist);
                    pq.add(new State(edge.targetId, newDist, curr.totalAqi + edge.aqi, curr));
                }
            }
        }
        return null;
    }

    public State findConstrainedOptimalPath(long startId, long endId, double maxDistance) {
        PriorityQueue<State> pq = new PriorityQueue<>(Comparator.comparingDouble(a -> a.totalAqi));
        Map<Long, List<double[]>> paretoFronts = new HashMap<>();
        Map<Long, GeoNode> graphNodes = graphService.getGraphNodes();

        pq.add(new State(startId, 0.0, 0.0, null));
        
        int visited = 0;
        while (!pq.isEmpty()) {
            State curr = pq.poll();
            
            boolean dominated = false;
            List<double[]> front = paretoFronts.computeIfAbsent(curr.nodeId, k -> new ArrayList<>());
            for (double[] pt : front) {
                if (pt[0] <= curr.totalDistance) {
                    dominated = true;
                    break;
                }
            }
            if (dominated) continue;
            
            front.add(new double[]{curr.totalDistance, curr.totalAqi});
            visited++;
            
            if (curr.nodeId == endId) {
                System.out.println("  [OK] Visited " + visited + " Pareto-optimal states");
                return curr;
            }
            
            GeoNode node = graphNodes.get(curr.nodeId);
            if (node == null) continue;
            
            for (Edge edge : node.neighbors) {
                double newDist = curr.totalDistance + edge.distance;
                if (newDist <= maxDistance) {
                    double newAqi = curr.totalAqi + edge.aqi;
                    pq.add(new State(edge.targetId, newDist, newAqi, curr));
                }
            }
        }
        return null;
    }

    public PathResult reconstructPath(State endState) {
        PathResult result = new PathResult();
        if (endState == null) return result;

        LinkedList<Long> nodePath = new LinkedList<>();
        State current = endState;
        while (current != null) {
            nodePath.addFirst(current.nodeId);
            current = current.prev;
        }

        result.pathNodeIds = new ArrayList<>(nodePath);
        result.nodeCount = nodePath.size();
        result.totalDistanceKm = endState.totalDistance;
        result.totalAqiExposure = endState.totalAqi;

        Map<Long, GeoNode> graphNodes = graphService.getGraphNodes();

        for (int i = 0; i < nodePath.size(); i++) {
            long nid = nodePath.get(i);
            GeoNode node = graphNodes.get(nid);

            if (i < nodePath.size() - 1) {
                long nextId = nodePath.get(i + 1);
                Edge edgeToNext = null;
                for (Edge e : node.neighbors) {
                    if (e.targetId == nextId) {
                        edgeToNext = e;
                        break;
                    }
                }

                if (edgeToNext != null && edgeToNext.geometry != null) {
                    int startIdx = (i == 0) ? 0 : 1;
                    for (int j = startIdx; j < edgeToNext.geometry.size(); j++) {
                        result.path.add(edgeToNext.geometry.get(j));
                    }
                } else {
                    GeoNode nextNode = graphNodes.get(nextId);
                    if (i == 0) {
                        result.path.add(new double[]{node.lat, node.lon});
                    }
                    result.path.add(new double[]{nextNode.lat, nextNode.lon});
                }
            } else if (nodePath.size() == 1) {
                result.path.add(new double[]{node.lat, node.lon});
            }
        }
        return result;
    }

    public PathResult dijkstra(long startId, long endId, double extraKm) {
        System.out.println("\n-- Dijkstra's Algorithm (Distance-Constrained) --");
        System.out.println("  Start: " + startId + " -> End: " + endId);

        State shortestPathState = calculateShortestPath(startId, endId);
        if (shortestPathState == null) {
            System.out.println("  [FAIL] No path found!");
            return new PathResult();
        }

        double shortestDist = shortestPathState.totalDistance;
        double maxDist = shortestDist + extraKm;
        System.out.println("  [OK] Absolute shortest dist: " + String.format(Locale.US, "%.2f", shortestDist) + " km");
        System.out.println("  [OK] Max allowed dist:       " + String.format(Locale.US, "%.2f", maxDist) + " km (+" + extraKm + " allowance)");

        State bestEndState = findConstrainedOptimalPath(startId, endId, maxDist);
        PathResult result = reconstructPath(bestEndState);
        if (result.nodeCount == 0) {
            System.out.println("  [FAIL] Path reconstruction failed!");
        } else {
            System.out.println("  [OK] Path found: " + result.nodeCount + " graph nodes");
            System.out.println("  [OK] Full geometry: " + result.path.size() + " coordinate points");
        }
        
        return result;
    }
}
