import { useEffect } from 'react';
import { MapContainer, TileLayer, CircleMarker, Polyline, Tooltip, Marker, useMap, useMapEvents } from 'react-leaflet';
import 'leaflet/dist/leaflet.css';
import L from 'leaflet';

// Fix typical Leaflet icon issue
delete (L.Icon.Default.prototype as any)._getIconUrl;
L.Icon.Default.mergeOptions({
  iconRetinaUrl: 'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.7.1/images/marker-icon-2x.png',
  iconUrl: 'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.7.1/images/marker-icon.png',
  shadowUrl: 'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.7.1/images/marker-shadow.png',
});

interface RouteData {
  path: [number, number][];
  totalDistanceKm: number;
  totalAqiExposure: number;
}

interface RouteMapProps {
  cleanRoute: RouteData | null;
  dirtyRoute: RouteData | null;
  startCoords: [number, number] | null;
  endCoords: [number, number] | null;
  graphData: any;
  onMapClick?: (lat: number, lng: number) => void;
  showNodes?: boolean;
  showEdges?: boolean;
}

const startIcon = new L.DivIcon({
  className: 'start-marker-icon',
  html: '<div style="background: #10b981; width: 24px; height: 24px; border-radius: 50%; border: 3px solid white; box-shadow: 0 4px 12px rgba(0,0,0,0.3); display: flex; align-items: center; justify-content: center; color: white; font-weight: bold; font-size: 14px;">S</div>',
  iconSize: [24, 24],
  iconAnchor: [12, 12]
});

const endIcon = new L.DivIcon({
  className: 'end-marker-icon',
  html: '<div style="background: #ef4444; width: 24px; height: 24px; border-radius: 50%; border: 3px solid white; box-shadow: 0 4px 12px rgba(0,0,0,0.3); display: flex; align-items: center; justify-content: center; color: white; font-weight: bold; font-size: 14px;">E</div>',
  iconSize: [24, 24],
  iconAnchor: [12, 12]
});

function aqiColor(aqi: number) {
    if (aqi <= 50) return '#10b981';
    if (aqi <= 100) return '#34d399';
    if (aqi <= 150) return '#f59e0b';
    if (aqi <= 200) return '#ea580c';
    if (aqi <= 300) return '#ef4444';
    return '#b91c1c';
}

function aqiRadius(aqi: number) {
    return 3 + (aqi / 100);
}

// Auto-fit bounds component
function MapBoundsUpdater({ graphData, cleanRoute, dirtyRoute, startCoords, endCoords }: any) {
  const map = useMap();
  
  useEffect(() => {
    const allCoords: [number, number][] = [];
    if (cleanRoute?.path) allCoords.push(...cleanRoute.path);
    if (dirtyRoute?.path) allCoords.push(...dirtyRoute.path);
    
    // If we have a calculated route, prioritize bounding to the route path
    if (cleanRoute?.path || dirtyRoute?.path) {
       const bounds = L.latLngBounds(allCoords);
       map.fitBounds(bounds.pad(0.15), { animate: true });
       return;
    }

    // Otherwise, handle manual selection
    allCoords.length = 0; // reset
    if (startCoords) allCoords.push(startCoords);
    if (endCoords) allCoords.push(endCoords);

    if (allCoords.length === 1) {
      // Intentionally deep zoom into the single selected coordinate
      map.flyTo(allCoords[0], 15, { animate: true, duration: 1.5 });
    } else if (allCoords.length > 1) {
      const bounds = L.latLngBounds(allCoords);
      map.fitBounds(bounds.pad(0.15), { animate: true });
    } else if (graphData?.summary?.bounds) {
      const { minLat, minLon, maxLat, maxLon } = graphData.summary.bounds;
      map.fitBounds(L.latLngBounds([minLat, minLon], [maxLat, maxLon]).pad(0.05));
    }
  }, [graphData, cleanRoute, dirtyRoute, startCoords, endCoords, map]);
  
  return null;
}

function MapClickHandler({ onMapClick }: { onMapClick?: (lat: number, lng: number) => void }) {
  useMapEvents({
    click(e) {
      if (onMapClick) onMapClick(e.latlng.lat, e.latlng.lng);
    },
  });
  return null;
}

export function RouteMap({ cleanRoute, dirtyRoute, startCoords, endCoords, graphData, onMapClick, showNodes, showEdges }: RouteMapProps) {
  return (
    <div style={{ width: '100%', height: '100%', position: 'relative' }}>
      <MapContainer
        center={[28.6139, 77.2090] as [number, number]}
        zoom={11}
        zoomControl={false}
        style={{ width: '100%', height: '100%', background: '#e2e8f0' }}
      >
        <TileLayer
          attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors &copy; <a href="https://carto.com/attributions">CARTO</a>'
          url='https://{s}.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}{r}.png'
          maxZoom={19}
          subdomains='abcd'
        />

        <MapBoundsUpdater 
          graphData={graphData} 
          cleanRoute={cleanRoute} 
          dirtyRoute={dirtyRoute} 
          startCoords={startCoords} 
          endCoords={endCoords} 
        />
        
        <MapClickHandler onMapClick={onMapClick} />

        {/* Graph Edges */}
        {showEdges !== false && graphData && graphData.edges && graphData.edges.map((edge: any, idx: number) => {
          const coords = edge.geo || [[edge.fromLat, edge.fromLon], [edge.toLat, edge.toLon]];
          return (
            <Polyline
              key={`edge-${idx}`}
              positions={coords}
              pathOptions={{ color: '#94a3b8', weight: 1.2, opacity: 0.4 }}
            />
          );
        })}

        {/* Graph Nodes */}
        {showNodes !== false && graphData && graphData.nodes && graphData.nodes.map((node: any) => (
          <CircleMarker
            key={`node-${node.id}`}
            center={[node.lat, node.lon]}
            radius={aqiRadius(node.aqi)}
            pathOptions={{ fillColor: aqiColor(node.aqi), color: aqiColor(node.aqi), fillOpacity: 0.7, weight: 1, opacity: 0.9 }}
          >
            <Tooltip direction="top" offset={[0, -8]} className="aqi-tooltip" opacity={1}>
              <div style={{ background: 'rgba(255, 255, 255, 0.95)', border: '1px solid currentColor', color: '#111827', padding: '6px 10px', borderRadius: '8px', fontSize: '12px', fontFamily: 'Inter, sans-serif' }}>
                <b style={{color: aqiColor(node.aqi)}}>Node {node.id}</b><br/>AQI: {node.aqi}<br/>Lat: {node.lat.toFixed(5)}<br/>Lon: {node.lon.toFixed(5)}<br/>Edges: {node.edges}
              </div>
            </Tooltip>
          </CircleMarker>
        ))}

        {/* Dirty Route (Shortest) */}
        {dirtyRoute && dirtyRoute.path.length > 0 && (
          <Polyline
            positions={dirtyRoute.path}
            pathOptions={{ color: '#8b5cf6', weight: 4.5, opacity: 0.85, dashArray: '6, 12', lineCap: 'round', lineJoin: 'round' }}
          />
        )}

        {/* Clean Route (Pollution-Aware) */}
        {cleanRoute && cleanRoute.path.length > 0 && (
          <>
            <Polyline
              positions={cleanRoute.path}
              pathOptions={{ color: '#4c9aff', weight: 8, opacity: 0.25, lineCap: 'round', lineJoin: 'round' }}
            />
            <Polyline
              positions={cleanRoute.path}
              pathOptions={{ color: '#4c9aff', weight: 3.5, opacity: 0.9, lineCap: 'round', lineJoin: 'round' }}
            />
          </>
        )}

        {/* Start / End Markers */}
        {cleanRoute && cleanRoute.path.length > 0 && (
          <>
            <Marker position={cleanRoute.path[0]} icon={startIcon}>
              <Tooltip direction="top" offset={[0, -15]} opacity={1}>
                <div style={{ background: 'rgba(15, 17, 23, 0.95)', border: '1px solid #1f2937', color: 'white', padding: '4px 8px', borderRadius: '6px', fontSize: '12px', fontFamily: 'Inter, sans-serif' }}>Start</div>
              </Tooltip>
            </Marker>
            <Marker position={cleanRoute.path[cleanRoute.path.length - 1]} icon={endIcon}>
              <Tooltip direction="top" offset={[0, -15]} opacity={1}>
                <div style={{ background: 'rgba(15, 17, 23, 0.95)', border: '1px solid #1f2937', color: 'white', padding: '4px 8px', borderRadius: '6px', fontSize: '12px', fontFamily: 'Inter, sans-serif' }}>End</div>
              </Tooltip>
            </Marker>
          </>
        )}

      </MapContainer>
      
      {/* Legend overlays */}
      <div style={{
        position: 'absolute',
        top: '20px',
        right: '20px',
        zIndex: 1000,
        background: 'rgba(15, 17, 23, 0.85)',
        backdropFilter: 'blur(20px)',
        border: '1px solid rgba(255, 255, 255, 0.06)',
        borderRadius: '12px',
        padding: '12px 16px',
        fontSize: '11px',
        color: 'rgba(154, 160, 166, 0.8)',
        fontFamily: "'Inter', sans-serif",
        display: 'flex',
        flexDirection: 'column',
        gap: '6px',
        boxShadow: '0 20px 40px rgba(0,0,0,0.4)'
      }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
          <div style={{ width: '20px', height: '3.5px', background: '#4c9aff', borderRadius: '2px' }}></div>
          <span style={{color: '#fff'}}>Pollution-Aware Route</span>
        </div>
        <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
          <div style={{
            width: '20px',
            height: '4px',
            borderBottom: '2px dashed #8b5cf6',
            marginBottom: '2px'
          }}></div>
          <span style={{color: '#fff'}}>Absolute Shortest Route</span>
        </div>
      </div>
      
      {!graphData && (
        <div style={{
           position: 'absolute', top: 0, left: 0, right: 0, bottom: 0, zIndex: 1000,
           display: 'flex', alignItems: 'center', justifyContent: 'center',
           background: 'rgba(15, 17, 23, 0.8)'
        }}>
           <div style={{ color: 'white', fontSize: '14px', display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '12px', fontFamily: 'Inter, sans-serif' }}>
              <div className="loading-spinner" style={{ width: '32px', height: '32px', border: '3px solid rgba(255,255,255,0.1)', borderTopColor: '#4c9aff', borderRadius: '50%', animation: 'spin 1s linear infinite' }}></div>
              Fetching road network data...
           </div>
           <style dangerouslySetInnerHTML={{__html: `@keyframes spin { to { transform: rotate(360deg); } }`}} />
        </div>
      )}
    </div>
  );
}
