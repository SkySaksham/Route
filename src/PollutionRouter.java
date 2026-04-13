import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;
import java.io.*;
import java.util.*;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Pollution-Aware Routing System
 * 
 * Parses OpenStreetMap XML data, builds a reduced road network graph,
 * assigns simulated AQI values, and computes least-polluted paths
 * using Dijkstra's algorithm.
 * 
 * Edge geometries follow actual road shapes from OSM data.
 * 
 * Usage: java PollutionRouter <osm_file> [startNodeId endNodeId]
 */
public class PollutionRouter {

    // -- Bounding box (Greater Delhi) ------------------------------------
    static final double MIN_LAT = 28.45, MAX_LAT = 28.75;
    static final double MIN_LON = 76.95, MAX_LON = 77.35;

    // -- Grid reduction target -------------------------------------------
    static final int TARGET_MIN_NODES = 2000;
    static final int TARGET_MAX_NODES = 5000;

    // -- Earth radius for Haversine (km) ---------------------------------
    static final double R = 6371.0;

    // ====================================================================
    //  DATA CLASSES
    // ====================================================================

    /** Represents a geographic node in the road network. */
    static class GeoNode {
        long id;
        double lat, lon;
        int aqi;
        List<Edge> neighbors = new ArrayList<>();

        GeoNode(long id, double lat, double lon) {
            this.id = id;
            this.lat = lat;
            this.lon = lon;
            this.aqi = 0;
        }
    }

    /** Represents a weighted edge with full road geometry. */
    static class Edge {
        long targetId;
        double distance;
        double aqi;
        List<double[]> geometry; // Full road geometry: list of [lat, lon]

        Edge(long targetId, double distance, double aqi, List<double[]> geometry) {
            this.targetId = targetId;
            this.distance = distance;
            this.aqi = aqi;
            this.geometry = geometry;
        }
    }

    /** Path search state for distance-constrained routing */
    static class State {
        long nodeId;
        double totalDistance;
        double totalAqi;
        State prev;

        State(long nodeId, double totalDistance, double totalAqi, State prev) {
            this.nodeId = nodeId;
            this.totalDistance = totalDistance;
            this.totalAqi = totalAqi;
            this.prev = prev;
        }
    }

    /** Result of a Dijkstra pathfinding computation. */
    static class PathResult {
        List<double[]> pathCoords = new ArrayList<>(); // Full road-following geometry
        List<Long> pathNodeIds = new ArrayList<>();     // Graph node IDs in the path
        double totalDistance;
        double totalAqiExposure;
        int nodeCount; // number of graph nodes in path
    }

    // ====================================================================
    //  STEP 1 & 2: OSM XML PARSING (SAX-based, memory efficient)
    // ====================================================================

    /** All parsed nodes: nodeId -> [lat, lon] */
    static Map<Long, double[]> allNodes = new HashMap<>();
    
    /** All parsed road ways: each is an ordered list of node IDs */
    static List<List<Long>> roadWays = new ArrayList<>();

    /**
     * SAX handler for streaming OSM XML parsing.
     * Extracts nodes and highway ways efficiently without loading entire DOM.
     */
    static class OsmHandler extends DefaultHandler {
        private List<Long> currentWayNodes = null;
        private boolean currentWayIsHighway = false;
        private boolean inWay = false;

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attrs) {
            if ("node".equals(qName)) {
                try {
                    long id = Long.parseLong(attrs.getValue("id"));
                    double lat = Double.parseDouble(attrs.getValue("lat"));
                    double lon = Double.parseDouble(attrs.getValue("lon"));
                    if (lat >= MIN_LAT && lat <= MAX_LAT && lon >= MIN_LON && lon <= MAX_LON) {
                        allNodes.put(id, new double[]{lat, lon});
                    }
                } catch (NumberFormatException e) {
                    // Skip malformed nodes
                }
            } else if ("way".equals(qName)) {
                inWay = true;
                currentWayNodes = new ArrayList<>();
                currentWayIsHighway = false;
            } else if (inWay && "nd".equals(qName)) {
                try {
                    long ref = Long.parseLong(attrs.getValue("ref"));
                    currentWayNodes.add(ref);
                } catch (NumberFormatException e) {
                    // Skip malformed refs
                }
            } else if (inWay && "tag".equals(qName)) {
                String k = attrs.getValue("k");
                if ("highway".equals(k)) {
                    currentWayIsHighway = true;
                }
            }
        }

        @Override
        public void endElement(String uri, String localName, String qName) {
            if ("way".equals(qName) && inWay) {
                if (currentWayIsHighway && currentWayNodes.size() >= 2) {
                    roadWays.add(currentWayNodes);
                }
                inWay = false;
                currentWayNodes = null;
            }
        }
    }

    static void parseOsm(String filePath) throws Exception {
        System.out.println("  Parsing OSM file: " + filePath);
        SAXParserFactory factory = SAXParserFactory.newInstance();
        SAXParser parser = factory.newSAXParser();
        parser.parse(new File(filePath), new OsmHandler());
        System.out.println("  [OK] Parsed " + allNodes.size() + " nodes");
        System.out.println("  [OK] Parsed " + roadWays.size() + " road ways");
    }

    // ====================================================================
    //  STEP 3: GRID-BASED NODE REDUCTION
    // ====================================================================

    static Map<Long, GeoNode> graphNodes = new LinkedHashMap<>();
    static Map<Long, Long> nodeMapping = new HashMap<>();

    static void reduceNodes() {
        System.out.println("\n-- Grid-Based Node Reduction --");

        Set<Long> roadNodeIds = new HashSet<>();
        for (List<Long> way : roadWays) {
            for (Long nid : way) {
                if (allNodes.containsKey(nid)) {
                    roadNodeIds.add(nid);
                }
            }
        }
        System.out.println("  Road-referenced nodes: " + roadNodeIds.size());

        // Binary search for optimal cell size
        double cellSize = 0.003;
        double lo = 0.0005, hi = 0.05;

        for (int iter = 0; iter < 30; iter++) {
            Map<String, Long> cellToNode = new HashMap<>();
            for (Long nid : roadNodeIds) {
                double[] coords = allNodes.get(nid);
                String key = (int) (coords[0] / cellSize) + "," + (int) (coords[1] / cellSize);
                cellToNode.putIfAbsent(key, nid);
            }
            int count = cellToNode.size();

            if (count >= TARGET_MIN_NODES && count <= TARGET_MAX_NODES) {
                break;
            } else if (count < TARGET_MIN_NODES) {
                hi = cellSize;
                cellSize = (lo + cellSize) / 2;
            } else {
                lo = cellSize;
                cellSize = (cellSize + hi) / 2;
            }
        }

        Map<String, Long> cellToNode = new HashMap<>();
        Map<Long, String> nodeToCellKey = new HashMap<>();
        for (Long nid : roadNodeIds) {
            double[] coords = allNodes.get(nid);
            String key = (int) (coords[0] / cellSize) + "," + (int) (coords[1] / cellSize);
            cellToNode.putIfAbsent(key, nid);
            nodeToCellKey.put(nid, key);
        }

        Set<Long> retainedIds = new HashSet<>(cellToNode.values());
        for (Long nid : retainedIds) {
            double[] coords = allNodes.get(nid);
            graphNodes.put(nid, new GeoNode(nid, coords[0], coords[1]));
        }

        for (Long nid : roadNodeIds) {
            String key = nodeToCellKey.get(nid);
            nodeMapping.put(nid, cellToNode.get(key));
        }

        System.out.println("  [OK] Reduced to " + graphNodes.size() + " nodes (cell size: " +
                           String.format("%.5f", cellSize) + " deg, ~" +
                           String.format("%.0f", cellSize * 111000) + "m)");
    }

    // ====================================================================
    //  STEP 4: AQI ASSIGNMENT
    // ====================================================================

    static void assignAqi() {
        System.out.println("\n-- AQI Zone Assignment --");
        Random rng = new Random(42);

        double centerLat = (MIN_LAT + MAX_LAT) / 2;
        double centerLon = (MIN_LON + MAX_LON) / 2;
        double maxDist = haversine(MIN_LAT, MIN_LON, centerLat, centerLon);

        int[] aqiCounts = new int[4];

        for (GeoNode node : graphNodes.values()) {
            double dist = haversine(node.lat, node.lon, centerLat, centerLon);
            double ratio = dist / maxDist;

            int aqi;
            if (ratio < 0.25) {
                aqi = 180 + rng.nextInt(120); // 180-300
                aqiCounts[0]++;
            } else if (ratio < 0.50) {
                aqi = 120 + rng.nextInt(100); // 120-220
                aqiCounts[1]++;
            } else if (ratio < 0.75) {
                aqi = 60 + rng.nextInt(80); // 60-140
                aqiCounts[2]++;
            } else {
                aqi = 20 + rng.nextInt(60); // 20-80
                aqiCounts[3]++;
            }

            node.aqi = aqi;
        }

        System.out.println("  [OK] AQI assigned to " + graphNodes.size() + " nodes");
        System.out.println("    Inner core (180-300): " + aqiCounts[0] + " nodes");
        System.out.println("    Mid zone   (120-220): " + aqiCounts[1] + " nodes");
        System.out.println("    Outer zone  (60-140): " + aqiCounts[2] + " nodes");
        System.out.println("    Edge zone   (20-80):  " + aqiCounts[3] + " nodes");
    }

    // ====================================================================
    //  STEP 5: GRAPH CONSTRUCTION (with road geometry)
    // ====================================================================

    static int edgeCount = 0;

    /**
     * Build graph edges by walking through each OSM way.
     * Tracks representative changes and stores ALL intermediate original
     * node coordinates as the edge geometry, so edges follow actual roads.
     */
    static void buildGraph() {
        System.out.println("\n-- Graph Construction (road-following edges) --");
        // Track which edges exist and store best geometry (most points)
        Map<String, List<double[]>> edgeGeometries = new HashMap<>();
        Map<String, Double> edgeDistances = new HashMap<>();

        for (List<Long> way : roadWays) {
            // Walk through way, track current representative and accumulate geometry
            Long prevRep = null;
            List<double[]> segmentCoords = new ArrayList<>();

            for (Long nodeId : way) {
                Long rep = nodeMapping.get(nodeId);
                double[] coords = allNodes.get(nodeId);

                if (rep == null || coords == null) continue;

                segmentCoords.add(coords);

                if (prevRep != null && !rep.equals(prevRep)) {
                    // Representative changed: create edge prevRep -> rep
                    String edgeKey = Math.min(prevRep, rep) + "-" + Math.max(prevRep, rep);

                    // Calculate actual road distance along the geometry
                    double segDist = 0;
                    for (int i = 1; i < segmentCoords.size(); i++) {
                        segDist += haversine(
                            segmentCoords.get(i - 1)[0], segmentCoords.get(i - 1)[1],
                            segmentCoords.get(i)[0], segmentCoords.get(i)[1]);
                    }

                    // Keep geometry with most detail (most intermediate points)
                    if (!edgeGeometries.containsKey(edgeKey) ||
                        segmentCoords.size() > edgeGeometries.get(edgeKey).size()) {

                        // Make a deep copy of the geometry
                        List<double[]> geo = new ArrayList<>();
                        for (double[] c : segmentCoords) {
                            geo.add(new double[]{c[0], c[1]});
                        }

                        // Ensure geometry starts at prevRep and ends at rep
                        GeoNode nodeA = graphNodes.get(prevRep);
                        GeoNode nodeB = graphNodes.get(rep);
                        // Determine direction: if prevRep < rep, store as-is
                        // otherwise store reversed (we'll handle direction later)
                        if (prevRep > rep) {
                            Collections.reverse(geo);
                        }

                        edgeGeometries.put(edgeKey, geo);
                        edgeDistances.put(edgeKey, segDist);
                    }

                    // Start new segment from current node
                    segmentCoords.clear();
                    segmentCoords.add(coords);
                }

                prevRep = rep;
            }
        }

        // Now create actual Edge objects from collected geometries
        for (Map.Entry<String, List<double[]>> entry : edgeGeometries.entrySet()) {
            String key = entry.getKey();
            List<double[]> geo = entry.getValue();
            double dist = edgeDistances.get(key);

            String[] parts = key.split("-");
            long idA = Long.parseLong(parts[0]);
            long idB = Long.parseLong(parts[1]);

            GeoNode nodeA = graphNodes.get(idA);
            GeoNode nodeB = graphNodes.get(idB);
            if (nodeA == null || nodeB == null) continue;

            double avgAqi = (nodeA.aqi + nodeB.aqi) / 2.0;

            // Forward geometry (A -> B)
            List<double[]> forwardGeo = new ArrayList<>(geo);

            // Reverse geometry (B -> A)
            List<double[]> reverseGeo = new ArrayList<>(geo);
            Collections.reverse(reverseGeo);

            nodeA.neighbors.add(new Edge(idB, dist, avgAqi, forwardGeo));
            nodeB.neighbors.add(new Edge(idA, dist, avgAqi, reverseGeo));
            edgeCount++;
        }

        System.out.println("  [OK] Built " + edgeCount + " edges with road geometry");

        // Count total geometry points
        int totalGeoPoints = 0;
        for (List<double[]> geo : edgeGeometries.values()) {
            totalGeoPoints += geo.size();
        }
        System.out.println("  [OK] Total geometry points: " + totalGeoPoints +
                           " (avg " + String.format("%.1f", (double) totalGeoPoints / edgeCount) + " per edge)");

        int isolated = 0;
        for (GeoNode n : graphNodes.values()) {
            if (n.neighbors.isEmpty()) isolated++;
        }
        System.out.println("  [OK] Connected nodes: " + (graphNodes.size() - isolated));
        System.out.println("  [!!] Isolated nodes: " + isolated);
    }

    static double findShortestDistance(long startId, long endId) {
        Map<Long, Double> dist = new HashMap<>();
        PriorityQueue<double[]> pq = new PriorityQueue<>(Comparator.comparingDouble(a -> a[0]));

        for (Long nid : graphNodes.keySet()) {
            dist.put(nid, Double.MAX_VALUE);
        }
        dist.put(startId, 0.0);
        pq.add(new double[]{0.0, startId});

        while (!pq.isEmpty()) {
            double[] curr = pq.poll();
            double currDist = curr[0];
            long currId = (long) curr[1];

            if (currDist > dist.getOrDefault(currId, Double.MAX_VALUE)) continue;
            if (currId == endId) return currDist;

            GeoNode node = graphNodes.get(currId);
            if (node == null) continue;

            for (Edge edge : node.neighbors) {
                double newDist = currDist + edge.distance;
                if (newDist < dist.getOrDefault(edge.targetId, Double.MAX_VALUE)) {
                    dist.put(edge.targetId, newDist);
                    pq.add(new double[]{newDist, edge.targetId});
                }
            }
        }
        return -1.0;
    }

    static State findConstrainedOptimalPath(long startId, long endId, double maxDistance) {
        PriorityQueue<State> pq = new PriorityQueue<>(Comparator.comparingDouble(a -> a.totalAqi));
        Map<Long, List<double[]>> paretoFronts = new HashMap<>();

        pq.add(new State(startId, 0.0, 0.0, null));
        
        int visited = 0;
        while (!pq.isEmpty()) {
            State curr = pq.poll();
            
            // Pareto dominance check to prune paths
            boolean dominated = false;
            List<double[]> front = paretoFronts.computeIfAbsent(curr.nodeId, k -> new ArrayList<>());
            for (double[] pt : front) {
                // Since PriorityQueue is ordered by AQI, previously visited states 
                // at this node MUST have <= AQI. So if an existing state's distance 
                // is <= curr.totalDistance, curr is strictly dominated.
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

    static State calculateCleanestPath(long startId, long endId) {
        System.out.println("\n-- Dijkstra's Algorithm (Absolute Cleanest Path) --");
        System.out.println("  Start: " + startId + " -> End: " + endId);
        
        PriorityQueue<State> pq = new PriorityQueue<>(Comparator.comparingDouble(a -> a.totalAqi));
        Map<Long, Double> bestAqi = new HashMap<>();

        for (Long nid : graphNodes.keySet()) {
            bestAqi.put(nid, Double.MAX_VALUE);
        }
        bestAqi.put(startId, 0.0);
        pq.add(new State(startId, 0.0, 0.0, null));
        
        int visited = 0;
        while (!pq.isEmpty()) {
            State curr = pq.poll();
            if (curr.totalAqi > bestAqi.getOrDefault(curr.nodeId, Double.MAX_VALUE)) continue;
            visited++;
            
            if (curr.nodeId == endId) {
                System.out.println("  [OK] Visited " + visited + " nodes for cleanest path");
                return curr;
            }
            
            GeoNode node = graphNodes.get(curr.nodeId);
            if (node == null) continue;
            
            for (Edge edge : node.neighbors) {
                double newAqi = curr.totalAqi + edge.aqi;
                if (newAqi < bestAqi.getOrDefault(edge.targetId, Double.MAX_VALUE)) {
                    bestAqi.put(edge.targetId, newAqi);
                    pq.add(new State(edge.targetId, curr.totalDistance + edge.distance, newAqi, curr));
                }
            }
        }
        System.out.println("  [FAIL] Cleanest path not found.");
        return null;
    }

    static PathResult reconstructPath(State endState) {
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
        result.totalDistance = endState.totalDistance;
        result.totalAqiExposure = endState.totalAqi;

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
                        result.pathCoords.add(edgeToNext.geometry.get(j));
                    }
                } else {
                    GeoNode nextNode = graphNodes.get(nextId);
                    if (i == 0) {
                        result.pathCoords.add(new double[]{node.lat, node.lon});
                    }
                    result.pathCoords.add(new double[]{nextNode.lat, nextNode.lon});
                }
            } else if (nodePath.size() == 1) {
                result.pathCoords.add(new double[]{node.lat, node.lon});
            }
        }
        return result;
    }

    /**
     * Compute distance-constrained (least-polluted) path.
     * Uses two-pass: shortest distance, then constrained search.
     */
    static PathResult dijkstra(long startId, long endId, double extraKm) {
        System.out.println("\n-- Dijkstra's Algorithm (Distance-Constrained) --");
        System.out.println("  Start: " + startId + " -> End: " + endId);

        double shortestDist = findShortestDistance(startId, endId);
        if (shortestDist < 0) {
            System.out.println("  [FAIL] No path found!");
            return new PathResult();
        }

        double maxDist = shortestDist + extraKm;
        System.out.println("  [OK] Absolute shortest dist: " + String.format(Locale.US, "%.2f", shortestDist) + " km");
        System.out.println("  [OK] Max allowed dist:       " + String.format(Locale.US, "%.2f", maxDist) + " km (+" + extraKm + " allowance)");

        State bestEndState = findConstrainedOptimalPath(startId, endId, maxDist);
        PathResult result = reconstructPath(bestEndState);
        if (result.nodeCount == 0) {
            System.out.println("  [FAIL] Path reconstruction failed!");
        } else {
            System.out.println("  [OK] Path found: " + result.nodeCount + " graph nodes");
            System.out.println("  [OK] Full geometry: " + result.pathCoords.size() + " coordinate points");
            System.out.println("  [OK] Total distance: " + String.format(Locale.US, "%.2f", result.totalDistance) + " km");
            System.out.println("  [OK] Total AQI exposure: " + String.format(Locale.US, "%.0f", result.totalAqiExposure));
        }
        
        return result;
    }

    // ====================================================================
    //  STEP 7: JSON EXPORT
    // ====================================================================

    static String pathToJsonString(PathResult result) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        if (result.nodeCount == 0) {
            sb.append("  \"error\": \"No path found\"\n}");
            return sb.toString();
        }
        sb.append("  \"path\": [\n");
        for (int i = 0; i < result.pathCoords.size(); i++) {
            double[] c = result.pathCoords.get(i);
            sb.append("    [").append(c[0]).append(", ").append(c[1]).append("]");
            if (i < result.pathCoords.size() - 1) sb.append(",");
            sb.append("\n");
        }
        sb.append("  ],\n");
        sb.append("  \"totalDistanceKm\": ").append(String.format(Locale.US, "%.3f", result.totalDistance)).append(",\n");
        sb.append("  \"totalAqiExposure\": ").append(String.format(Locale.US, "%.0f", result.totalAqiExposure)).append(",\n");
        sb.append("  \"nodeCount\": ").append(result.nodeCount).append(",\n");
        sb.append("  \"geometryPoints\": ").append(result.pathCoords.size()).append("\n");
        sb.append("}\n");
        return sb.toString();
    }

    static void exportPathJson(PathResult result, String filePath) throws IOException {
        String json = pathToJsonString(result);
        try (FileWriter fw = new FileWriter(filePath)) {
            fw.write(json);
        }
        System.out.println("  [OK] Path exported to " + filePath +
                           " (" + result.pathCoords.size() + " geometry points)");
    }

    /**
     * Export the full graph with road-following edge geometries.
     */
    static void exportGraphJson(String filePath) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");

        // Nodes
        sb.append("  \"nodes\": [\n");
        int ni = 0;
        for (GeoNode node : graphNodes.values()) {
            sb.append("    {\"id\": ").append(node.id)
              .append(", \"lat\": ").append(node.lat)
              .append(", \"lon\": ").append(node.lon)
              .append(", \"aqi\": ").append(node.aqi)
              .append(", \"edges\": ").append(node.neighbors.size())
              .append("}");
            if (ni < graphNodes.size() - 1) sb.append(",");
            sb.append("\n");
            ni++;
        }
        sb.append("  ],\n");

        // Edges with full road geometry
        sb.append("  \"edges\": [\n");
        Set<String> written = new HashSet<>();
        int ei = 0;

        for (GeoNode node : graphNodes.values()) {
            for (Edge e : node.neighbors) {
                String key = Math.min(node.id, e.targetId) + "-" + Math.max(node.id, e.targetId);
                if (written.contains(key)) continue;
                written.add(key);

                if (ei > 0) sb.append(",\n");

                sb.append("    {\"from\": ").append(node.id)
                  .append(", \"to\": ").append(e.targetId)
                  .append(", \"distance\": ").append(String.format(Locale.US, "%.3f", e.distance))
                  .append(", \"aqi\": ").append(String.format(Locale.US, "%.1f", e.aqi));

                // Write geometry array
                sb.append(", \"geo\": [");
                for (int gi = 0; gi < e.geometry.size(); gi++) {
                    double[] c = e.geometry.get(gi);
                    sb.append("[").append(c[0]).append(",").append(c[1]).append("]");
                    if (gi < e.geometry.size() - 1) sb.append(",");
                }
                sb.append("]}");
                ei++;
            }
        }

        sb.append("\n  ],\n");
        sb.append("  \"summary\": {\n");
        sb.append("    \"totalNodes\": ").append(graphNodes.size()).append(",\n");
        sb.append("    \"totalEdges\": ").append(written.size()).append(",\n");
        sb.append("    \"bounds\": {\"minLat\": ").append(MIN_LAT)
          .append(", \"maxLat\": ").append(MAX_LAT)
          .append(", \"minLon\": ").append(MIN_LON)
          .append(", \"maxLon\": ").append(MAX_LON)
          .append("}\n");
        sb.append("  }\n");
        sb.append("}\n");

        try (FileWriter fw = new FileWriter(filePath)) {
            fw.write(sb.toString());
        }
        System.out.println("  [OK] Graph exported to " + filePath + " (" + graphNodes.size() +
                           " nodes, " + written.size() + " edges with geometry)");
    }

    // ====================================================================
    //  UTILITIES
    // ====================================================================

    static double haversine(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                   Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                   Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    static long findNearestConnectedNode(double lat, double lon) {
        long bestId = -1;
        double bestDist = Double.MAX_VALUE;
        for (GeoNode node : graphNodes.values()) {
            if (node.neighbors.isEmpty()) continue;
            double d = haversine(lat, lon, node.lat, node.lon);
            if (d < bestDist) {
                bestDist = d;
                bestId = node.id;
            }
        }
        return bestId;
    }

    // ====================================================================
    //  MAIN
    // ====================================================================

    public static void main(String[] args) throws Exception {
        System.out.println("+----------------------------------------------+");
        System.out.println("|   POLLUTION-AWARE ROUTING SYSTEM             |");
        System.out.println("|   Delhi Road Network -- API Server Mode      |");
        System.out.println("+----------------------------------------------+");
        System.out.println();

        String osmFile = args.length > 0 ? args[0] : "data/delhi_roads.osm";

        System.out.println("-- Step 1-2: Parsing OSM XML --");
        parseOsm(osmFile);
        reduceNodes();
        assignAqi();
        buildGraph();
        exportGraphJson("output/graph.json");

        // Compute a default route and export it mostly for initial page load check
        long startId = findNearestConnectedNode(28.50, 77.00);
        long endId = findNearestConnectedNode(28.70, 77.30);
        PathResult result = dijkstra(startId, endId, 0.0);
        if (result.nodeCount > 0) exportPathJson(result, "output/path.json");

        System.out.println("\n-- Starting HTTP API Server --");
        HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
        
        // Serve static files
        server.createContext("/", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                String uri = exchange.getRequestURI().getPath();
                if (uri.equals("/") || uri.equals("")) uri = "/web/index.html";
                // Prevent directory traversal
                if (uri.contains("..")) {
                    exchange.sendResponseHeaders(403, -1);
                    return;
                }
                
                Path file = Paths.get("." + uri);
                if (Files.exists(file) && !Files.isDirectory(file)) {
                    byte[] bytes = Files.readAllBytes(file);
                    exchange.sendResponseHeaders(200, bytes.length);
                    OutputStream os = exchange.getResponseBody();
                    os.write(bytes);
                    os.close();
                } else {
                    String response = "404 Not Found\n";
                    exchange.sendResponseHeaders(404, response.length());
                    OutputStream os = exchange.getResponseBody();
                    os.write(response.getBytes());
                    os.close();
                }
            }
        });

        // Dynamic routing API
        server.createContext("/api/route", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                // Parse query params
                String query = exchange.getRequestURI().getQuery();
                if (query == null) query = "";
                Map<String, String> params = new HashMap<>();
                for (String param : query.split("&")) {
                    String[] pair = param.split("=");
                    if (pair.length > 1) {
                        params.put(pair[0], pair[1]);
                    }
                }

                String response = "";
                try {
                    double slat = Double.parseDouble(params.get("startLat"));
                    double slon = Double.parseDouble(params.get("startLon"));
                    double elat = Double.parseDouble(params.get("endLat"));
                    double elon = Double.parseDouble(params.get("endLon"));

                    long sNode = findNearestConnectedNode(slat, slon);
                    long eNode = findNearestConnectedNode(elat, elon);
                    
                    double extraKm = 0.0;
                    if (params.containsKey("extraKm")) {
                        try { extraKm = Double.parseDouble(params.get("extraKm")); } catch (Exception ignore) {}
                    }

                    if (sNode == -1 || eNode == -1) {
                        response = "{\"error\": \"Could not map coordinates to network nodes\"}";
                    } else {
                        PathResult computed = dijkstra(sNode, eNode, extraKm);
                        response = pathToJsonString(computed);
                    }
                } catch (Exception e) {
                    response = "{\"error\": \"Invalid parameters: " + e.getMessage() + "\"}";
                }

                exchange.getResponseHeaders().set("Content-Type", "application/json");
                byte[] bytes = response.getBytes();
                exchange.sendResponseHeaders(200, bytes.length);
                OutputStream os = exchange.getResponseBody();
                os.write(bytes);
                os.close();
            }
        });

        server.createContext("/api/cleanest-route", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                String query = exchange.getRequestURI().getQuery();
                if (query == null) query = "";
                Map<String, String> params = new HashMap<>();
                for (String param : query.split("&")) {
                    String[] pair = param.split("=");
                    if (pair.length > 1) params.put(pair[0], pair[1]);
                }

                String response;
                try {
                    double slat = Double.parseDouble(params.get("startLat"));
                    double slon = Double.parseDouble(params.get("startLon"));
                    double elat = Double.parseDouble(params.get("endLat"));
                    double elon = Double.parseDouble(params.get("endLon"));

                    long sNode = findNearestConnectedNode(slat, slon);
                    long eNode = findNearestConnectedNode(elat, elon);

                    if (sNode == -1 || eNode == -1) {
                        response = "{\"error\": \"Could not map coordinates to network nodes\"}";
                    } else {
                        State cleanest = calculateCleanestPath(sNode, eNode);
                        PathResult computed = reconstructPath(cleanest);
                        response = pathToJsonString(computed);
                    }
                } catch (Exception e) {
                    response = "{\"error\": \"Invalid parameters: " + e.getMessage() + "\"}";
                }

                exchange.getResponseHeaders().set("Content-Type", "application/json");
                byte[] bytes = response.getBytes();
                exchange.sendResponseHeaders(200, bytes.length);
                OutputStream os = exchange.getResponseBody();
                os.write(bytes);
                os.close();
            }
        });

        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        
        System.out.println("==============================================");
        System.out.println("  SERVER RUNNING on http://localhost:8080");
        System.out.println("  Open http://localhost:8080/web/index.html");
        System.out.println("==============================================");
    }
}
