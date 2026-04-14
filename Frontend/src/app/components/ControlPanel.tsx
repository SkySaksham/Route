import React from 'react';

interface RouteData {
  path: [number, number][];
  totalDistanceKm: number;
  totalAqiExposure: number;
  nodeCount: number;
}

interface ControlPanelProps {
  startCoords: [number, number] | null;
  endCoords: [number, number] | null;
  startAddress: string | null;
  endAddress: string | null;
  extraKm: number;
  setExtraKm: (val: number) => void;
  cleanRoute: RouteData | null;
  dirtyRoute: RouteData | null;
  loading: boolean;
  error: string | null;
  onReset: () => void;
  showNodes: boolean;
  setShowNodes: (val: boolean) => void;
  showEdges: boolean;
  setShowEdges: (val: boolean) => void;
}

export function ControlPanel({
  startCoords,
  endCoords,
  startAddress,
  endAddress,
  extraKm,
  setExtraKm,
  cleanRoute,
  dirtyRoute,
  loading,
  error,
  onReset,
  showNodes,
  setShowNodes,
  showEdges,
  setShowEdges
}: ControlPanelProps) {

  const aqiDifference = cleanRoute && dirtyRoute
    ? ((dirtyRoute.totalAqiExposure - cleanRoute.totalAqiExposure) / dirtyRoute.totalAqiExposure * 100)
    : 0;

  const distanceDifference = cleanRoute && dirtyRoute
    ? (cleanRoute.totalDistanceKm - dirtyRoute.totalDistanceKm)
    : 0;

  // Assume avg city speed of 30 km/h (0.5 km/min) => 2 mins per km
  const getEstimatedTime = (distanceKm: number) => {
     const mins = Math.round(distanceKm * 2);
     if (mins < 60) return `${mins} min`;
     const hours = Math.floor(mins / 60);
     const remainingMins = mins % 60;
     return `${hours} hr ${remainingMins} min`;
  };

  return (
    <div className="control-panel">
      <div className="panel-header">
        <h1 className="panel-title">VAYU PATH</h1>
        <p className="panel-subtitle">Eco-conscious routing for Delhi NCR</p>
      </div>

      {!startCoords || !endCoords ? (
        <div className="click-prompt">
          <div className="click-prompt-icon">📍</div>
          <div>
            Select your <b>Start</b> and <b>End</b> destinations directly on the map to begin.
          </div>
        </div>
      ) : null}

      {(startCoords || endCoords) && (
        <div className="info-box">
          <div className="info-box-title">Selected Locations</div>
          {startCoords && (
            <div className="coord-row">
              <span className="coord-label">
                <span style={{ color: 'var(--air-clean)', fontSize: '16px' }}>●</span> Origin
              </span>
              <span className="coord-value" style={{ maxWidth: '200px', textAlign: 'right', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }} title={startAddress || `${startCoords[0].toFixed(4)}, ${startCoords[1].toFixed(4)}`}>
                {startAddress || `${startCoords[0].toFixed(4)}, ${startCoords[1].toFixed(4)}`}
              </span>
            </div>
          )}
          {endCoords && (
            <div className="coord-row" style={{ paddingTop: startCoords ? '8px' : 0 }}>
              <span className="coord-label">
                <span style={{ color: 'var(--air-hazardous)', fontSize: '16px' }}>●</span> Destination
              </span>
              <span className="coord-value" style={{ maxWidth: '200px', textAlign: 'right', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }} title={endAddress || `${endCoords[0].toFixed(4)}, ${endCoords[1].toFixed(4)}`}>
                {endAddress || `${endCoords[0].toFixed(4)}, ${endCoords[1].toFixed(4)}`}
              </span>
            </div>
          )}
        </div>
      )}

      <div className="form-section">
        <div className="section-label">Smart Distance Allowance</div>
        <div className="slider-container">
          <input
            type="range"
            min="0"
            max="10"
            step="0.5"
            value={extraKm}
            onChange={(e) => setExtraKm(parseFloat(e.target.value))}
            className="slider-input"
          />
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <div className="slider-value">+{extraKm.toFixed(1)} km detour limit</div>
            <div style={{ fontSize: '11px', color: 'var(--text-secondary)' }}>For cleaner air</div>
          </div>
        </div>
      </div>

      <div className="button-group" style={{ flexWrap: 'wrap' }}>
        <button className="btn btn-secondary" onClick={onReset} disabled={loading && !startCoords && !endCoords} style={{ flex: '1 1 100%' }}>
          Reset Selection
        </button>
        <button className="btn btn-secondary" onClick={() => setShowNodes(!showNodes)} style={{ flex: '1 1 45%', padding: '10px', fontSize: '12px' }}>
          {showNodes ? 'Hide AQI Nodes' : 'Show AQI Nodes'}
        </button>
        <button className="btn btn-secondary" onClick={() => setShowEdges(!showEdges)} style={{ flex: '1 1 45%', padding: '10px', fontSize: '12px' }}>
          {showEdges ? 'Hide Streets' : 'Show Streets'}
        </button>
      </div>

      {error && (
        <div className="error-message">
          {error}
        </div>
      )}

      {loading && (
        <div className="loading-indicator">
          <div className="loading-spinner"></div>
          <span>Computing optimal path...</span>
        </div>
      )}

    </div>
  );
}
