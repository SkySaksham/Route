package com.pollutionrouter.model;

import java.util.ArrayList;
import java.util.List;

public class PathResult {
    public List<double[]> path = new ArrayList<>();
    public List<Long> pathNodeIds = new ArrayList<>();
    public double totalDistanceKm;
    public double totalAqiExposure;
    public int nodeCount;
}
