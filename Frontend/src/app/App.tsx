import { useState, useEffect } from 'react';
import { RouteMap } from './components/RouteMap';
import { ControlPanel } from './components/ControlPanel';
import { RouteResultsPanel } from './components/RouteResultsPanel';
import '../styles/pollution-app.css';

interface RouteData {
  path: [number, number][];
  pathNodeIds: number[];
  totalDistanceKm: number;
  totalAqiExposure: number;
  nodeCount: number;
}

export default function App() {
  const [cleanRoute, setCleanRoute] = useState<RouteData | null>(null);
  const [dirtyRoute, setDirtyRoute] = useState<RouteData | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // App holds the global start/end states now
  const [startCoords, setStartCoords] = useState<[number, number] | null>(null);
  const [endCoords, setEndCoords] = useState<[number, number] | null>(null);
  
  // Addresses
  const [startAddress, setStartAddress] = useState<string | null>(null);
  const [endAddress, setEndAddress] = useState<string | null>(null);

  // Extra Km threshold
  const [extraKm, setExtraKm] = useState(2);

  const [graphData, setGraphData] = useState<any>(null);

  // Layer toggles
  const [showNodes, setShowNodes] = useState(true);
  const [showEdges, setShowEdges] = useState(true);

  const API_BASE = 'http://localhost:8080/api';

  useEffect(() => {
    fetch('http://localhost:8080/output/graph.json')
      .then(res => res.json())
      .then(data => setGraphData(data))
      .catch(console.error);
  }, []);

  // When both coordinates are set, we fetch the route
  useEffect(() => {
    if (startCoords && endCoords) {
       handleRouteCalculate(startCoords[0], startCoords[1], endCoords[0], endCoords[1], extraKm);
    }
  }, [startCoords, endCoords, extraKm]);

  const reverseGeocode = async (lat: number, lon: number): Promise<string> => {
    try {
      const res = await fetch(`https://nominatim.openstreetmap.org/reverse?format=json&lat=${lat}&lon=${lon}&zoom=18&addressdetails=1`);
      const data = await res.json();
      if (data && data.address) {
         // Create a nice looking address string
         const parts = [];
         if (data.address.road) parts.push(data.address.road);
         if (data.address.suburb || data.address.neighbourhood) parts.push(data.address.suburb || data.address.neighbourhood);
         if (data.address.city || data.address.town || data.address.state_district) parts.push(data.address.city || data.address.town || data.address.state_district);
         
         if (parts.length > 0) return parts.join(', ');
         return data.display_name.split(',').slice(0, 3).join(', ');
      }
    } catch(e) {
      console.error(e);
    }
    return `${lat.toFixed(4)}, ${lon.toFixed(4)}`;
  }

  // Click handler from RouteMap
  const handleMapClick = async (lat: number, lng: number) => {
    if (startCoords && endCoords) {
       // Reset on third click
       setStartCoords([lat, lng]);
       setEndCoords(null);
       setCleanRoute(null);
       setDirtyRoute(null);
       setStartAddress('Fetching...');
       setEndAddress(null);
       const address = await reverseGeocode(lat, lng);
       setStartAddress(address);
    } else if (!startCoords) {
       setStartCoords([lat, lng]);
       setStartAddress('Fetching...');
       const address = await reverseGeocode(lat, lng);
       setStartAddress(address);
    } else if (!endCoords) {
       setEndCoords([lat, lng]);
       setEndAddress('Fetching...');
       const address = await reverseGeocode(lat, lng);
       setEndAddress(address);
    }
  };

  const handleRouteCalculate = async (
    startLat: number,
    startLon: number,
    endLat: number,
    endLon: number,
    currentExtraKm: number
  ) => {
    setLoading(true);
    setError(null);

    try {
      // Fetch both routes in parallel
      const [cleanResponse, dirtyResponse] = await Promise.all([
        fetch(
          `${API_BASE}/route?startLat=${startLat}&startLon=${startLon}&endLat=${endLat}&endLon=${endLon}&extraKm=${currentExtraKm}`
        ),
        fetch(
          `${API_BASE}/shortest-route?startLat=${startLat}&startLon=${startLon}&endLat=${endLat}&endLon=${endLon}`
        ),
      ]);

      if (!cleanResponse.ok || !dirtyResponse.ok) {
        throw new Error('Failed to fetch routes from API');
      }

      const cleanData = await cleanResponse.json();
      const dirtyData = await dirtyResponse.json();

      setCleanRoute(cleanData);
      setDirtyRoute(dirtyData);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'An error occurred while calculating routes');
      setCleanRoute(null);
      setDirtyRoute(null);
    } finally {
      setLoading(false);
    }
  };

  const handleReset = () => {
    setStartCoords(null);
    setEndCoords(null);
    setCleanRoute(null);
    setDirtyRoute(null);
    setStartAddress(null);
    setEndAddress(null);
    setExtraKm(2);
  };

  return (
    <div className="app-container">
      <div className="map-container" style={{ position: 'relative', overflow: 'hidden' }}>
        <RouteMap
          cleanRoute={cleanRoute}
          dirtyRoute={dirtyRoute}
          startCoords={startCoords}
          endCoords={endCoords}
          graphData={graphData}
          onMapClick={handleMapClick}
          showNodes={showNodes}
          showEdges={showEdges}
        />
      </div>

      <ControlPanel
        startCoords={startCoords}
        endCoords={endCoords}
        startAddress={startAddress}
        endAddress={endAddress}
        extraKm={extraKm}
        setExtraKm={setExtraKm}
        cleanRoute={cleanRoute}
        dirtyRoute={dirtyRoute}
        loading={loading}
        error={error}
        onReset={handleReset}
        showNodes={showNodes}
        setShowNodes={setShowNodes}
        showEdges={showEdges}
        setShowEdges={setShowEdges}
      />

      <RouteResultsPanel
        cleanRoute={cleanRoute}
        dirtyRoute={dirtyRoute}
      />

      <div className="info-badge">
        <div className="api-status-dot"></div>
        <div>
          <span className="info-badge-label">Live App Status</span>
          <div style={{ fontSize: '11px', marginTop: '2px', fontWeight: 500 }}>{API_BASE} connected</div>
        </div>
      </div>
    </div>
  );
}