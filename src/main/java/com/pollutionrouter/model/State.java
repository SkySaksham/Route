package com.pollutionrouter.model;

public class State {
    public long nodeId;
    public double totalDistance;
    public double totalAqi;
    public State prev;

    public State(long nodeId, double totalDistance, double totalAqi, State prev) {
        this.nodeId = nodeId;
        this.totalDistance = totalDistance;
        this.totalAqi = totalAqi;
        this.prev = prev;
    }
}
