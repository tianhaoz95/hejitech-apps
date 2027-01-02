import React, { useState } from 'react';
import { Collapsible } from '@base-ui/react/collapsible';
import { Accordion } from '@base-ui/react/accordion';
import { Dialog } from '@base-ui/react/dialog';
import { Menu } from '@base-ui/react/menu';
import { Switch } from '@base-ui/react/switch';
import { Slider } from '@base-ui/react/slider';
import {
  ChevronRight,
  ChevronDown,
  Share2,
  MoreHorizontal,
  Layers,
  Sparkles,
  Sliders,
  Check,
  X,
} from 'lucide-react';

interface WorkspaceDoc {
  id: string;
  shortTitle: string;
  title: string;
  summary: string;
  status: string;
  updated: string;
  metrics: { label: string; value: string }[];
  body: string[];
}

const DOCS: WorkspaceDoc[] = [
  {
    id: 'surfaces',
    shortTitle: 'Paper Architecture',
    title: 'Contemporary Paper Surfaces',
    summary: 'Pure neutral planes, crisp 1px hairlines, and sculpted ambient shadows.',
    status: 'Active Spec',
    updated: 'Updated 8m ago',
    metrics: [
      { label: 'Surface Tiers', value: '5 planes' },
      { label: 'Base Radius', value: '12px' },
      { label: 'Contrast', value: 'AAA' },
    ],
    body: [
      'Modern Origami avoids nostalgic paper textures in favor of architectural clarity: crisp studio-white planes in light mode, matte obsidian layers in dark mode, and precision directional shadows that communicate physical depth immediately.',
      'Built on unstyled @base-ui/react primitives, every interaction retains native-grade keyboard navigation, focus management, and composability.',
    ],
  },
  {
    id: 'motion',
    shortTitle: 'Fold Choreography',
    title: '3D Crease Motion Language',
    summary: 'Fast, purposeful perspective hinges with critically damped lighting.',
    status: 'In Review',
    updated: 'Updated 1h ago',
    metrics: [
      { label: 'Spatial Curve', value: '360ms' },
      { label: 'Effects Curve', value: '170ms' },
      { label: 'Reduced Mode', value: 'Auto' },
    ],
    body: [
      'Folding transitions stay brisk and responsive (170ms–440ms), pivoting directly from the trigger edge using Base UI transform origins so overlays feel physically attached to the canvas.',
      'Pair fold geometry with critically damped opacity curves for crease shadows so lighting never overshoots or flickers.',
    ],
  },
  {
    id: 'tokens',
    shortTitle: 'Token Pipeline',
    title: 'Cross-Platform Design Tokens',
    summary: 'One W3C token graph feeding Web CSS, SwiftUI, and Jetpack Compose.',
    status: 'Draft v1.0',
    updated: 'Updated yesterday',
    metrics: [
      { label: 'Color Moods', value: '3 themes' },
      { label: 'Primitives', value: '12 wired' },
      { label: 'Overrides', value: '0' },
    ],
    body: [
      'Every component consumes semantic tokens (--ori-sheet, --ori-crease, --ori-accent) rather than hardcoded hex values—allowing instant switching between Monochrome, Cobalt, Jade, and Obsidian Dark.',
      'Drag the Measure slider in the inspector to preview live responsive layout rhythm.',
    ],
  },
];

export function AtelierPreview() {
  const [activeId, setActiveId] = useState<string>('surfaces');
  const [folderOpen, setFolderOpen] = useState<boolean>(true);
  const [measure, setMeasure] = useState<number>(64);
  const [showMetrics, setShowMetrics] = useState<boolean>(true);
  const [compactType, setCompactType] = useState<boolean>(false);
  const [copiedShare, setCopiedShare] = useState<boolean>(false);

  const activeDoc = DOCS.find((d) => d.id === activeId) ?? DOCS[0];

  return (
    <section>
      <div className="section-head">
        <div>
          <span className="pill-tag">
            <span className="signal-dot" />
            Product Composition
          </span>
          <h2>Full Workspace Preview</h2>
        </div>
        <p>
          How Origami&apos;s Base UI primitives come together inside a modern productivity app—clean
          sidebar navigation, sheet-flip documents, folded inspector panels, and modal dialogs.
        </p>
      </div>

      <div className="atelier-frame">
        {/* Window Top Chrome */}
        <div className="atelier-windowbar">
          <div className="row" style={{ gap: 12 }}>
            <div className="window-dots" aria-hidden="true">
              <span />
              <span />
              <span />
            </div>
            <span className="mono muted" style={{ fontSize: 11.5 }}>
              origami / workspace / {activeDoc.id}
            </span>
          </div>

          <div className="row" style={{ gap: 8 }}>
            <Dialog.Root
              onOpenChange={(open) => {
                if (!open) setCopiedShare(false);
              }}
            >
              <Dialog.Trigger className="ori-btn ori-btn-sm ori-btn-primary">
                <Share2 size={12} /> Share
              </Dialog.Trigger>
              <Dialog.Portal>
                <Dialog.Backdrop className="ori-dialog-backdrop" />
                <Dialog.Popup className="ori-dialog-popup">
                  <div className="between">
                    <span className="pill-tag">
                      <span className="signal-dot" />
                      Share Document
                    </span>
                    <Dialog.Close className="ori-btn ori-btn-ghost ori-btn-sm" aria-label="Close">
                      <X size={15} />
                    </Dialog.Close>
                  </div>
                  <Dialog.Title className="ori-dialog-title">{activeDoc.title}</Dialog.Title>
                  <Dialog.Description className="ori-dialog-desc">
                    Anyone with this link can inspect the live document and its motion specs.
                  </Dialog.Description>
                  <div style={{ marginBottom: 16 }}>
                    <input
                      className="ori-input"
                      readOnly
                      value={`https://origami.app/spec/${activeDoc.id}`}
                    />
                  </div>
                  <div className="between">
                    <span className="mono muted" style={{ fontSize: 11 }}>
                      {copiedShare ? 'Copied to clipboard' : 'Read-only preview link'}
                    </span>
                    <button
                      type="button"
                      className="ori-btn ori-btn-primary ori-btn-sm"
                      onClick={() => setCopiedShare(true)}
                    >
                      {copiedShare ? <Check size={13} /> : <Share2 size={13} />}
                      {copiedShare ? 'Copied' : 'Copy Link'}
                    </button>
                  </div>
                </Dialog.Popup>
              </Dialog.Portal>
            </Dialog.Root>

            <Menu.Root>
              <Menu.Trigger className="ori-btn ori-btn-sm" aria-label="Document options">
                <MoreHorizontal size={14} />
              </Menu.Trigger>
              <Menu.Portal>
                <Menu.Positioner sideOffset={6} align="end" className="ori-popup-positioner">
                  <Menu.Popup className="ori-flap-popup ori-menu-popup">
                    <Menu.Item
                      className="ori-menu-item"
                      onClick={() => setShowMetrics((v) => !v)}
                    >
                      <span>Show Spec Metrics</span>
                      <span className="ori-kbd">{showMetrics ? 'ON' : 'OFF'}</span>
                    </Menu.Item>
                    <Menu.Item
                      className="ori-menu-item"
                      onClick={() => setCompactType((v) => !v)}
                    >
                      <span>Compact Density</span>
                      <span className="ori-kbd">{compactType ? 'ON' : 'OFF'}</span>
                    </Menu.Item>
                  </Menu.Popup>
                </Menu.Positioner>
              </Menu.Portal>
            </Menu.Root>
          </div>
        </div>

        {/* 3-Pane Body */}
        <div className="atelier-body">
          {/* Sidebar */}
          <aside className="atelier-sidebar">
            <div className="between" style={{ padding: '0 8px' }}>
              <span className="mono muted" style={{ fontSize: 10.5, letterSpacing: '0.06em' }}>
                SPECIFICATIONS
              </span>
              <span className="ori-badge">{DOCS.length}</span>
            </div>

            <Collapsible.Root open={folderOpen} onOpenChange={setFolderOpen}>
              <Collapsible.Trigger
                className="atelier-nav-item"
                style={{ fontWeight: 600, color: 'var(--ori-ink)' }}
              >
                <span className="row" style={{ gap: 6 }}>
                  {folderOpen ? <ChevronDown size={14} /> : <ChevronRight size={14} />}
                  Origami Core
                </span>
              </Collapsible.Trigger>
              <Collapsible.Panel style={{ paddingLeft: 6, marginTop: 4 }}>
                <div style={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
                  {DOCS.map((doc, idx) => (
                    <button
                      key={doc.id}
                      type="button"
                      className="atelier-nav-item"
                      data-active={activeId === doc.id}
                      onClick={() => setActiveId(doc.id)}
                    >
                      <span className="row" style={{ gap: 8 }}>
                        {idx === 0 ? (
                          <Layers size={13} />
                        ) : idx === 1 ? (
                          <Sparkles size={13} />
                        ) : (
                          <Sliders size={13} />
                        )}
                        <span>{doc.shortTitle}</span>
                      </span>
                    </button>
                  ))}
                </div>
              </Collapsible.Panel>
            </Collapsible.Root>

            <div
              className="atelier-sidebar-engine"
              style={{
                marginTop: 'auto',
                padding: '12px 10px',
                borderRadius: 10,
                background: 'var(--ori-canvas)',
                border: '1px solid var(--ori-crease)',
              }}
            >
              <div className="mono muted" style={{ fontSize: 10, marginBottom: 3 }}>
                PRIMITIVE ENGINE
              </div>
              <div style={{ fontSize: 12.5, fontWeight: 600 }}>@base-ui/react 1.10</div>
              <div className="muted" style={{ fontSize: 11.5 }}>
                Unstyled · Accessible · Composable
              </div>
            </div>
          </aside>

          {/* Main Document Canvas */}
          <div className="atelier-canvas">
            <article
              key={activeDoc.id}
              className="ori-sheet-lifted atelier-doc-sheet"
              style={{
                animation: 'oriSheetTurn var(--ori-dur-fold) var(--ori-ease-spatial)',
                transformOrigin: 'top center',
              }}
            >
              <div className="between">
                <span className="ori-badge ori-badge-accent">{activeDoc.status}</span>
                <span className="mono muted" style={{ fontSize: 11 }}>
                  {activeDoc.updated}
                </span>
              </div>

              <div>
                <h3
                  style={{
                    fontSize: compactType ? 22 : 26,
                    fontWeight: 600,
                    letterSpacing: '-0.03em',
                    margin: '2px 0 6px',
                    lineHeight: 1.15,
                  }}
                >
                  {activeDoc.title}
                </h3>
                <p style={{ margin: 0, fontSize: 14, color: 'var(--ori-ink-secondary)' }}>
                  {activeDoc.summary}
                </p>
              </div>

              {showMetrics && (
                <div className="metric-strip">
                  {activeDoc.metrics.map((m) => (
                    <div key={m.label} className="metric-tile">
                      <span>{m.label}</span>
                      <strong>{m.value}</strong>
                    </div>
                  ))}
                </div>
              )}

              <hr className="ori-crease-line" />

              <div
                style={{
                  maxWidth: `${measure}ch`,
                  display: 'flex',
                  flexDirection: 'column',
                  gap: compactType ? 10 : 14,
                  fontSize: compactType ? 13.5 : 14.5,
                  lineHeight: compactType ? 1.6 : 1.7,
                  color: 'var(--ori-ink-secondary)',
                }}
              >
                {activeDoc.body.map((para, i) => (
                  <p key={i} style={{ margin: 0 }}>
                    {para}
                  </p>
                ))}
              </div>
            </article>
          </div>

          {/* Right Inspector */}
          <aside className="atelier-inspector">
            <span className="mono muted" style={{ fontSize: 10.5, letterSpacing: '0.06em' }}>
              INSPECTOR
            </span>

            <Accordion.Root className="ori-accordion" defaultValue={['layout', 'display']}>
              <Accordion.Item value="layout" className="ori-accordion-item">
                <Accordion.Header className="ori-accordion-header">
                  <Accordion.Trigger
                    className="ori-accordion-trigger"
                    style={{ padding: '10px 12px', fontSize: 12.5 }}
                  >
                    <span>Layout Measure</span>
                    <ChevronDown size={14} className="ori-accordion-chevron" />
                  </Accordion.Trigger>
                </Accordion.Header>
                <Accordion.Panel className="ori-accordion-panel">
                  <div className="ori-accordion-fold-leaf" style={{ padding: 12 }}>
                    <Slider.Root
                      className="ori-slider-root"
                      value={measure}
                      min={38}
                      max={72}
                      step={2}
                      onValueChange={(v) => setMeasure(typeof v === 'number' ? v : v[0])}
                    >
                      <div className="between" style={{ fontSize: 12 }}>
                        <span>Column Width</span>
                        <span className="mono muted">{measure}ch</span>
                      </div>
                      <Slider.Control className="ori-slider-control">
                        <Slider.Track className="ori-slider-track">
                          <Slider.Indicator className="ori-slider-indicator" />
                          <Slider.Thumb className="ori-slider-thumb" aria-label="Column width" />
                        </Slider.Track>
                      </Slider.Control>
                    </Slider.Root>
                  </div>
                </Accordion.Panel>
              </Accordion.Item>

              <Accordion.Item value="display" className="ori-accordion-item">
                <Accordion.Header className="ori-accordion-header">
                  <Accordion.Trigger
                    className="ori-accordion-trigger"
                    style={{ padding: '10px 12px', fontSize: 12.5 }}
                  >
                    <span>View Options</span>
                    <ChevronDown size={14} className="ori-accordion-chevron" />
                  </Accordion.Trigger>
                </Accordion.Header>
                <Accordion.Panel className="ori-accordion-panel">
                  <div
                    className="ori-accordion-fold-leaf"
                    style={{ padding: 12, display: 'flex', flexDirection: 'column', gap: 12 }}
                  >
                    <div className="between" style={{ fontSize: 12.5 }}>
                      <span>Spec metrics</span>
                      <Switch.Root
                        className="ori-switch"
                        checked={showMetrics}
                        onCheckedChange={setShowMetrics}
                        aria-label="Show spec metrics"
                      >
                        <Switch.Thumb className="ori-switch-thumb" />
                      </Switch.Root>
                    </div>
                    <div className="between" style={{ fontSize: 12.5 }}>
                      <span>Compact density</span>
                      <Switch.Root
                        className="ori-switch"
                        checked={compactType}
                        onCheckedChange={setCompactType}
                        aria-label="Compact density"
                      >
                        <Switch.Thumb className="ori-switch-thumb" />
                      </Switch.Root>
                    </div>
                  </div>
                </Accordion.Panel>
              </Accordion.Item>
            </Accordion.Root>
          </aside>
        </div>
      </div>
    </section>
  );
}
