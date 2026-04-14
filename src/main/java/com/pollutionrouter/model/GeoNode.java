package com.pollutionrouter.model;

import java.util.ArrayList;
import java.util.List;

public class GeoNode {
    public long id;
    public double lat;
    public double lon;
    public int aqi;
    public List<Edge> neighbors = new ArrayList<>();

    public GeoNode(long id, double lat, double lon) {
        this.id = id;
        this.lat = lat;
        this.lon = lon;
        this.aqi = 0;
    }
}
