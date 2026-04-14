package com.pollutionrouter.model;

import java.util.List;

public class Edge {
    public long targetId;
    public double distance;
    public double aqi;
    public List<double[]> geometry;

    public Edge(long targetId, double distance, double aqi, List<double[]> geometry) {
        this.targetId = targetId;
        this.distance = distance;
        this.aqi = aqi;
        this.geometry = geometry;
    }
}
