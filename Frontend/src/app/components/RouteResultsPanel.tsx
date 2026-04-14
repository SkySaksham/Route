import React from 'react';

interface RouteData {
  path: [number, number][];
  totalDistanceKm: number;
  totalAqiExposure: number;
  nodeCount: number;
}

interface RouteResultsPanelProps {
  cleanRoute: RouteData | null;
  dirtyRoute: RouteData | null;
}

export function RouteResultsPanel({ cleanRoute, dirtyRoute }: RouteResultsPanelProps) {
  if (!cleanRoute || !dirtyRoute) {
    return null;
  }

  const aqiDifference = ((dirtyRoute.totalAqiExposure - cleanRoute.totalAqiExposure) / dirtyRoute.totalAqiExposure) * 100;
  const distanceDifference = cleanRoute.totalDistanceKm - dirtyRoute.totalDistanceKm;

  const getEstimatedTime = (distanceKm: number) => {
     const mins = Math.round(distanceKm * 2);
     if (mins < 60) return `${mins} min`;
     const hours = Math.floor(mins / 60);
     const remainingMins = mins % 60;
     return `${hours} hr ${remainingMins} min`;
  };

  return (
    <div className="results-panel">
      <div className="route-comparison" style={{ marginTop: 0 }}>
        
        <div className="reduction-box" style={{ marginBottom: '24px' }}>
           <div style={{ fontSize: '11px', textTransform: 'uppercase', fontWeight: 700, color: 'var(--air-clean)' }}>Pollution Prevented</div>
           <div className="reduction-number">-{Math.max(0, aqiDifference).toFixed(1)}%</div>
           <div className="reduction-text">
             You avoided heavily polluted zones by taking a <b>{distanceDifference.toFixed(1)} km</b> wider route.
           </div>
        </div>

        <div className="route-card clean-route">
          <div className="route-card-header">
            <div className="route-title">
              <div className="route-indicator"></div>
              Vayu Clean Route
            </div>
          </div>
          <div className="route-stats" style={{ gridTemplateColumns: '1fr 1fr 1fr' }}>
            <div className="stat-item">
              <div className="stat-label">Dist.</div>
              <div className="stat-value neutral">{cleanRoute.totalDistanceKm.toFixed(2)} km</div>
            </div>
            <div className="stat-item">
              <div className="stat-label">Time</div>
              <div className="stat-value neutral">{getEstimatedTime(cleanRoute.totalDistanceKm)}</div>
            </div>
            <div className="stat-item">
              <div className="stat-label" style={{ whiteSpace: 'nowrap' }}>Exp. Exposure</div>
              <div className="stat-value">{cleanRoute.totalAqiExposure.toFixed(0)}</div>
            </div>
          </div>
        </div>

        <div className="route-card dirty-route">
          <div className="route-card-header">
            <div className="route-title" style={{ color: 'var(--text-secondary)' }}>
              <div className="route-indicator" style={{ background: 'var(--text-secondary)', boxShadow: 'none' }}></div>
              Conventional Route
            </div>
          </div>
          <div className="route-stats" style={{ gridTemplateColumns: '1fr 1fr 1fr' }}>
            <div className="stat-item">
              <div className="stat-label">Dist.</div>
              <div className="stat-value neutral">{dirtyRoute.totalDistanceKm.toFixed(2)} km</div>
            </div>
            <div className="stat-item">
              <div className="stat-label">Time</div>
              <div className="stat-value neutral">{getEstimatedTime(dirtyRoute.totalDistanceKm)}</div>
            </div>
            <div className="stat-item">
              <div className="stat-label" style={{ whiteSpace: 'nowrap' }}>Exp. Exposure</div>
              <div className="stat-value">{dirtyRoute.totalAqiExposure.toFixed(0)}</div>
            </div>
          </div>
        </div>

        <div className="journey-action" style={{ marginTop: '24px' }}>
           <button className="btn btn-primary" style={{ width: '100%', fontSize: '18px', padding: '16px', display: 'flex', justifyContent: 'center', alignItems: 'center', gap: '8px' }} onClick={() => alert('VayuPath Navigation started on the lowest-pollution route!')}>
              <span style={{ fontSize: '22px' }}>↗</span> Start Journey
           </button>
        </div>

      </div>
    </div>
  );
}
