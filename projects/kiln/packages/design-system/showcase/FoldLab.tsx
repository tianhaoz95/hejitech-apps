import React, { useEffect, useState } from 'react';
import { Slider } from '@base-ui/react/slider';
import { Layers, Play, Pause, RotateCcw } from 'lucide-react';

export function FoldLab() {
  const [angle, setAngle] = useState<number>(34);
  const [breathing, setBreathing] = useState<boolean>(false);

  useEffect(() => {
    if (!breathing) return;
    let raf = 0;
    const start = performance.now();
    const tick = (now: number) => {
      const t = (now - start) / 1000;
      const next = Math.round(32 + Math.sin(t * 1.5 - Math.PI / 2) * 30);
      setAngle(next);
      raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, [breathing]);

  const rad = (angle * Math.PI) / 180;
  const creaseShade = Math.min(0.92, Math.sin(rad) * 0.88);
  const sheenOpacity = Math.min(0.85, Math.sin(rad) * 0.72);
  const panelHeight = 78;
  const compressY = (panelHeight - panelHeight * Math.cos(rad)) * 0.55;

  return (
    <div className="ori-sheet fold-lab">
      <div className="fold-lab-header">
        <span className="fold-lab-title">
          <Layers size={14} />
          Interactive 3D Fold Physics
        </span>
        <span className="fold-angle-pill">
          θ {angle}° · light {(creaseShade * 100).toFixed(0)}%
        </span>
      </div>

      <div className="fold-stage" aria-label="Interactive 3D folded sheet specimen">
        <div
          className="zfold-assembly"
          style={{
            transform: `translateY(${(compressY - 26).toFixed(1)}px) rotateX(${(angle * 0.14).toFixed(1)}deg)`,
          }}
        >
          {/* Plane 1: Header plane */}
          <div className="zfold-panel zfold-panel-top">
            <div className="zfold-label">
              <small>PLANE 01 · ANCHOR</small>
              <strong>Base Sheet</strong>
            </div>
            <span className="zfold-meta">0°</span>
          </div>

          {/* Plane 2: Valley fold plane */}
          <div
            className="zfold-panel zfold-panel-mid"
            style={{
              transform: `rotateX(${-angle}deg)`,
            }}
          >
            <div
              className="zfold-shade"
              style={{ ['--fold-shade' as string]: creaseShade.toFixed(3) }}
            />
            <div className="zfold-label">
              <small>PLANE 02 · VALLEY HINGE</small>
              <strong>Crease Shadow</strong>
            </div>
            <span className="zfold-meta">-{angle}°</span>

            {/* Plane 3: Counter-fold specular plane */}
            <div
              className="zfold-panel zfold-panel-bot"
              style={{
                position: 'absolute',
                top: '100%',
                left: -1,
                right: -1,
                width: 'calc(100% + 2px)',
                transform: `rotateX(${angle * 1.9}deg)`,
              }}
            >
              <div
                className="zfold-sheen"
                style={{ ['--fold-sheen' as string]: sheenOpacity.toFixed(3) }}
              />
              <div className="zfold-label">
                <small>PLANE 03 · SPECULAR</small>
                <strong>Spatial Spring</strong>
              </div>
              <span className="zfold-meta">+{Math.round(angle * 0.9)}°</span>
            </div>
          </div>
        </div>
      </div>

      <div className="fold-controls">
        <Slider.Root
          className="ori-slider-root"
          value={angle}
          min={0}
          max={72}
          step={1}
          onValueChange={(val) => {
            setBreathing(false);
            setAngle(typeof val === 'number' ? val : val[0]);
          }}
        >
          <div className="between" style={{ fontSize: 12 }}>
            <span style={{ fontWeight: 500 }}>Fold Angle</span>
            <span className="mono muted">{angle === 0 ? 'Flat' : `${angle}°`}</span>
          </div>
          <Slider.Control className="ori-slider-control">
            <Slider.Track className="ori-slider-track">
              <Slider.Indicator className="ori-slider-indicator" />
              <Slider.Thumb className="ori-slider-thumb" aria-label="Fold angle" />
            </Slider.Track>
          </Slider.Control>
        </Slider.Root>

        <div className="fold-presets">
          <button
            type="button"
            className={`ori-btn ori-btn-sm ${angle === 0 && !breathing ? 'ori-btn-primary' : ''}`}
            onClick={() => {
              setBreathing(false);
              setAngle(0);
            }}
          >
            <RotateCcw size={12} /> Flat
          </button>
          <button
            type="button"
            className={`ori-btn ori-btn-sm ${angle === 34 && !breathing ? 'ori-btn-primary' : ''}`}
            onClick={() => {
              setBreathing(false);
              setAngle(34);
            }}
          >
            34° Crease
          </button>
          <button
            type="button"
            className={`ori-btn ori-btn-sm ${angle === 64 && !breathing ? 'ori-btn-primary' : ''}`}
            onClick={() => {
              setBreathing(false);
              setAngle(64);
            }}
          >
            64° Z-Fold
          </button>
          <button
            type="button"
            className={`ori-btn ori-btn-sm ${breathing ? 'ori-btn-primary' : ''}`}
            onClick={() => setBreathing((b) => !b)}
            style={{ marginLeft: 'auto' }}
          >
            {breathing ? <Pause size={12} /> : <Play size={12} />}
            {breathing ? 'Pause' : 'Animate'}
          </button>
        </div>
      </div>
    </div>
  );
}
