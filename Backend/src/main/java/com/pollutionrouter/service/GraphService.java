package com.pollutionrouter.service;

import com.pollutionrouter.model.Edge;
import com.pollutionrouter.model.GeoNode;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.*;

@Service
public class GraphService {

    private static final double MIN_LAT = 28.45, MAX_LAT = 28.75;
    private static final double MIN_LON = 76.95, MAX_LON = 77.35;
    private static final int TARGET_MIN_NODES = 2000;
    private static final int TARGET_MAX_NODES = 5000;
    private static final double R = 6371.0;

    private Map<Long, double[]> allNodes = new HashMap<>();
    private List<List<Long>> roadWays = new ArrayList<>();

    public Map<Long, GeoNode> graphNodes = new LinkedHashMap<>();
    private Map<Long, Long> nodeMapping = new HashMap<>();

    public Map<Long, GeoNode> getGraphNodes() {
        return graphNodes;
    }

    @PostConstruct
    public void initGraph() {
        try {
            parseOsm("data/delhi_roads.osm");
            reduceNodes();
            assignAqi();
            buildGraph();
            exportGraphJson();
        } catch (Exception e) {
            e.printStackTrace();
            System.err.println("Failed to initialize graph from XML");
        }
    }

    private class OsmHandler extends DefaultHandler {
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
                } catch (NumberFormatException e) { }
            } else if ("way".equals(qName)) {
                inWay = true;
                currentWayNodes = new ArrayList<>();
                currentWayIsHighway = false;
            } else if (inWay && "nd".equals(qName)) {
                try {
                    long ref = Long.parseLong(attrs.getValue("ref"));
                    currentWayNodes.add(ref);
                } catch (NumberFormatException e) { }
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

    private void parseOsm(String filePath) throws Exception {
        System.out.println("  Parsing OSM file: " + filePath);
        SAXParserFactory factory = SAXParserFactory.newInstance();
        SAXParser parser = factory.newSAXParser();
        parser.parse(new File(filePath), new OsmHandler());
        System.out.println("  [OK] Parsed " + allNodes.size() + " nodes");
        System.out.println("  [OK] Parsed " + roadWays.size() + " road ways");
    }

    private void reduceNodes() {
        System.out.println("\n-- Grid-Based Node Reduction --");
        Set<Long> roadNodeIds = new HashSet<>();
        for (List<Long> way : roadWays) {
            for (Long nid : way) {
                if (allNodes.containsKey(nid)) {
                    roadNodeIds.add(nid);
                }
            }
        }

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

            if (count >= TARGET_MIN_NODES && count <= TARGET_MAX_NODES) break;
            else if (count < TARGET_MIN_NODES) {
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
        System.out.println("  [OK] Reduced to " + graphNodes.size() + " nodes");
    }

    public double haversine(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                   Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                   Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }

    private void assignAqi() {
        System.out.println("\n-- AQI Zone Assignment --");
        Random rng = new Random(42);
        double centerLat = (MIN_LAT + MAX_LAT) / 2;
        double centerLon = (MIN_LON + MAX_LON) / 2;
        double maxDist = haversine(MIN_LAT, MIN_LON, centerLat, centerLon);

        for (GeoNode node : graphNodes.values()) {
            double dist = haversine(node.lat, node.lon, centerLat, centerLon);
            double ratio = dist / maxDist;
            int aqi;
            if (ratio < 0.25) aqi = 180 + rng.nextInt(120);
            else if (ratio < 0.50) aqi = 120 + rng.nextInt(100);
            else if (ratio < 0.75) aqi = 60 + rng.nextInt(80);
            else aqi = 20 + rng.nextInt(60);
            node.aqi = aqi;
        }
    }

    private void buildGraph() {
        Map<String, List<double[]>> edgeGeometries = new HashMap<>();
        Map<String, Double> edgeDistances = new HashMap<>();
        int edgeCount = 0;

        for (List<Long> way : roadWays) {
            Long prevRep = null;
            List<double[]> segmentCoords = new ArrayList<>();

            for (Long nodeId : way) {
                Long rep = nodeMapping.get(nodeId);
                double[] coords = allNodes.get(nodeId);
                if (rep == null || coords == null) continue;

                segmentCoords.add(coords);

                if (prevRep != null && !rep.equals(prevRep)) {
                    String edgeKey = Math.min(prevRep, rep) + "-" + Math.max(prevRep, rep);
                    double segDist = 0;
                    for (int i = 1; i < segmentCoords.size(); i++) {
                        segDist += haversine(
                            segmentCoords.get(i - 1)[0], segmentCoords.get(i - 1)[1],
                            segmentCoords.get(i)[0], segmentCoords.get(i)[1]);
                    }

                    if (!edgeGeometries.containsKey(edgeKey) ||
                        segmentCoords.size() > edgeGeometries.get(edgeKey).size()) {
                        List<double[]> geo = new ArrayList<>();
                        for (double[] c : segmentCoords) geo.add(new double[]{c[0], c[1]});
                        if (prevRep > rep) Collections.reverse(geo);
                        edgeGeometries.put(edgeKey, geo);
                        edgeDistances.put(edgeKey, segDist);
                    }
                    segmentCoords.clear();
                    segmentCoords.add(coords);
                }
                prevRep = rep;
            }
        }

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
            List<double[]> forwardGeo = new ArrayList<>(geo);
            List<double[]> reverseGeo = new ArrayList<>(geo);
            Collections.reverse(reverseGeo);

            nodeA.neighbors.add(new Edge(idB, dist, avgAqi, forwardGeo));
            nodeB.neighbors.add(new Edge(idA, dist, avgAqi, reverseGeo));
            edgeCount++;
        }
        System.out.println("  [OK] Built " + edgeCount + " edges");
    }

    private void exportGraphJson() {
        try {
            File outDir = new File("output");
            if (!outDir.exists()) outDir.mkdirs();

            StringBuilder sb = new StringBuilder();
            sb.append("{\n  \"nodes\": [\n");

            List<GeoNode> nodeList = new ArrayList<>(graphNodes.values());
            for (int ni = 0; ni < nodeList.size(); ni++) {
                GeoNode node = nodeList.get(ni);
                sb.append("    {\"id\":").append(node.id)
                  .append(", \"lat\":").append(node.lat)
                  .append(", \"lon\":").append(node.lon)
                  .append(", \"aqi\":").append(node.aqi)
                  .append(", \"edges\":").append(node.neighbors.size())
                  .append("}");
                if (ni < nodeList.size() - 1) sb.append(",");
                sb.append("\n");
            }

            // Collect all unique edges into a list first, then join with commas (avoids trailing comma bug)
            Set<String> exportedEdgeKeys = new HashSet<>();
            List<String> edgeJsons = new ArrayList<>();

            for (GeoNode node : graphNodes.values()) {
                for (Edge edge : node.neighbors) {
                    long minId = Math.min(node.id, edge.targetId);
                    long maxId = Math.max(node.id, edge.targetId);
                    String key = minId + "-" + maxId;

                    if (exportedEdgeKeys.add(key)) {
                        GeoNode target = graphNodes.get(edge.targetId);
                        if (target == null) continue;

                        StringBuilder ej = new StringBuilder();
                        ej.append("    {\"source\":").append(node.id)
                          .append(", \"target\":").append(edge.targetId)
                          .append(", \"fromLat\":").append(node.lat)
                          .append(", \"fromLon\":").append(node.lon)
                          .append(", \"toLat\":").append(target.lat)
                          .append(", \"toLon\":").append(target.lon)
                          .append(", \"geo\":[");

                        if (edge.geometry != null) {
                            for (int i = 0; i < edge.geometry.size(); i++) {
                                double[] g = edge.geometry.get(i);
                                ej.append("[").append(g[0]).append(",").append(g[1]).append("]");
                                if (i < edge.geometry.size() - 1) ej.append(",");
                            }
                        }
                        ej.append("]}");
                        edgeJsons.add(ej.toString());
                    }
                }
            }

            sb.append("  ],\n  \"edges\": [\n");
            for (int i = 0; i < edgeJsons.size(); i++) {
                sb.append(edgeJsons.get(i));
                if (i < edgeJsons.size() - 1) sb.append(",");
                sb.append("\n");
            }

            // Compute bounds
            double minLat = Double.MAX_VALUE, maxLat = -Double.MAX_VALUE;
            double minLon = Double.MAX_VALUE, maxLon = -Double.MAX_VALUE;
            for (GeoNode node : graphNodes.values()) {
                if (node.lat < minLat) minLat = node.lat;
                if (node.lat > maxLat) maxLat = node.lat;
                if (node.lon < minLon) minLon = node.lon;
                if (node.lon > maxLon) maxLon = node.lon;
            }

            sb.append("  ],\n  \"summary\": {\n");
            sb.append("    \"totalNodes\": ").append(graphNodes.size()).append(",\n");
            sb.append("    \"totalEdges\": ").append(edgeJsons.size()).append(",\n");
            sb.append("    \"bounds\": {\n");
            sb.append("      \"minLat\": ").append(minLat).append(",\n");
            sb.append("      \"maxLat\": ").append(maxLat).append(",\n");
            sb.append("      \"minLon\": ").append(minLon).append(",\n");
            sb.append("      \"maxLon\": ").append(maxLon).append("\n");
            sb.append("    }\n  }\n}\n");

            try (FileWriter fw = new FileWriter("output/graph.json")) {
                fw.write(sb.toString());
            }
            System.out.println("  [OK] Graph exported to output/graph.json (" + edgeJsons.size() + " unique edges)");
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}

