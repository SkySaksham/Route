# Pollution Routing API Documentation

This REST API allows you to compute distance-constrained pollution-aware routes around the Delhi area.

## Base URL
`http://localhost:8080/api`

---

## 1. Retrieve Constrained Optimal Route
Computes the path that minimizes AQI exposure subject to a maximum distance constraint (`shortest path + extraKm`).

**Endpoint:**  
`GET /route`

**Query Parameters:**
| Parameter | Type   | Required | Default | Description |
|-----------|--------|----------|---------|-------------|
| `startLat`| double | Yes      | -       | Latitude of origin point |
| `startLon`| double | Yes      | -       | Longitude of origin point |
| `endLat`  | double | Yes      | -       | Latitude of destination point |
| `endLon`  | double | Yes      | -       | Longitude of destination point |
| `extraKm` | double | No       | 0.0     | Maximum extra kilometers allowed above the absolute shortest distance to bypass pollution. |

**Success Response (200 OK):**
```json
{
  "path": [
    [28.6139, 77.2090],
    [28.6140, 77.2091]
    // ... complete route geometry for mapping
  ],
  "pathNodeIds": [ 1234567, 1234568 ],
  "totalDistanceKm": 5.42,
  "totalAqiExposure": 1250.0,
  "nodeCount": 35
}
```

**Error Responses (400 / 500):**
```json
{
  "error": "Could not map coordinates to network nodes"
}
```

---

## 2. Retrieve Absolute Shortest Route
Computes the baseline geometric shortest path between the points, completely ignoring AQI. Mostly used as a visual "dirty" baseline reference.

**Endpoint:**  
`GET /shortest-route`

**Query Parameters:**
| Parameter | Type   | Required | Description |
|-----------|--------|----------|-------------|
| `startLat`| double | Yes      | Latitude of origin point |
| `startLon`| double | Yes      | Longitude of origin point |
| `endLat`  | double | Yes      | Latitude of destination point |
| `endLon`  | double | Yes      | Longitude of destination point |

**Success Response (200 OK):**
```json
{
  "path": [
    [28.6139, 77.2090],
    [28.6140, 77.2091]
  ],
  "pathNodeIds": [ 1234567, 1234568 ],
  "totalDistanceKm": 2.10,
  "totalAqiExposure": 845.0,
  "nodeCount": 15
}
```
