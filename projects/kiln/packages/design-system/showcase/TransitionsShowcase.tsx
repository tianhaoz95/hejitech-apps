import React, { useState } from 'react';
import { Dialog } from '@base-ui/react/dialog';
import {
  ChevronDown,
  RotateCw,
  Plus,
  PanelRight,
  Bell,
  Layers,
  FileText,
  Sparkles,
  Check,
  X,
  ArrowRight,
  Sliders,
  Activity,
  LayoutGrid,
  Send,
  Bookmark,
  Camera,
  Mic,
} from 'lucide-react';

interface ToastItem {
  id: number;
  title: string;
  detail: string;
  leaving?: boolean;
}

const TOAST_SAMPLES = [
  { title: 'Sheet synced to cloud', detail: 'origami-tokens.json · 14ms' },
  { title: 'Crease preset saved', detail: 'Spatial spring · 360ms' },
  { title: 'Exported to SwiftUI', detail: '12 tokens compiled cleanly' },
  { title: 'Comment folded in', detail: 'Mina marked layout as ready' },
];

type RouteId = 'overview' | 'activity' | 'settings';
type RouteStyle = 'unfold' | 'book' | 'parallax';

export function TransitionsShowcase() {
  // 1. Multi-step Bifold Letter Card
  const [bifoldOpen, setBifoldOpen] = useState<boolean>(false);

  // 2. 3D Sheet Flip Card
  const [flipped, setFlipped] = useState<boolean>(false);

  // 3. Fan-out Paper Deck
  const [fanOpen, setFanOpen] = useState<boolean>(false);
  const [fanPicked, setFanPicked] = useState<string>('Tap the deck button to fan out actions');

  // 4. Hinged Side-Crease Sheet (Base UI Dialog)
  const [sideNote, setSideNote] = useState<string>('Ready to review fold tokens');

  // 5. Folded Notification Toast Stack
  const [toasts, setToasts] = useState<ToastItem[]>([
    { id: 1, title: 'Origami motion ready', detail: 'Tap below to unfold another slip' },
  ]);
  const [toastCounter, setToastCounter] = useState<number>(2);

  // 6. Page / Route Transition Explorer
  const [route, setRoute] = useState<RouteId>('overview');
  const [routeStyle, setRouteStyle] = useState<RouteStyle>('unfold');

  const triggerToast = () => {
    const sample = TOAST_SAMPLES[(toastCounter - 1) % TOAST_SAMPLES.length];
    const id = toastCounter;
    setToastCounter((c) => c + 1);
    setToasts((prev) => [{ id, ...sample }, ...prev].slice(0, 3));
  };

  const dismissToast = (id: number) => {
    setToasts((prev) => prev.map((t) => (t.id === id ? { ...t, leaving: true } : t)));
    window.setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 300);
  };

  return (
    <section>
      <div className="section-head">
        <div>
          <span className="pill-tag">
            <span className="signal-dot" />
            Real-World Origami Choreography
          </span>
          <h2>Signature Folding Transitions</h2>
        </div>
        <p>
          Six practical transitions engineered for real apps—cascading bifold cards, specular sheet
          flips, fanned action decks, spine-hinged drawers, pleated toasts, and 3D route turns.
        </p>
      </div>

      <div className="showcase-grid">
        {/* 1. CASCADING 2-STEP BIFOLD CARD */}
        <div className="ori-sheet demo-card">
          <div className="demo-card-head">
            <div>
              <h3>Cascading Bifold Unfold</h3>
              <p>Two sequential hinges unfold like a folded boarding pass or summary card.</p>
            </div>
            <span className="ori-badge ori-badge-accent">Bifold</span>
          </div>

          <div className="demo-stage bifold-stage">
            <div className="bifold-wrapper" data-open={bifoldOpen}>
              {/* Header leaf (always flat) */}
              <button
                type="button"
                className="bifold-head"
                onClick={() => setBifoldOpen((v) => !v)}
                aria-expanded={bifoldOpen}
              >
                <div style={{ display: 'flex', flexDirection: 'column', gap: 2, textAlign: 'left' }}>
                  <span className="mono muted" style={{ fontSize: 10.5 }}>
                    RELEASE · v2.4.0
                  </span>
                  <strong style={{ fontSize: 14, letterSpacing: '-0.015em' }}>
                    Origami Motion Engine
                  </strong>
                </div>
                <span className="row" style={{ gap: 6 }}>
                  <span className="ori-badge">{bifoldOpen ? 'Fold' : 'Unfold'}</span>
                  <ChevronDown size={15} className="bifold-chevron" />
                </span>
              </button>

              {/* First unfolding leaf */}
              <div className="bifold-body">
                <div className="bifold-body-inner">
                  <div className="bifold-leaf bifold-leaf-1">
                    <div className="bifold-shadow" />
                    <div className="between" style={{ fontSize: 12.5 }}>
                      <span className="muted">Spatial hinge</span>
                      <span className="mono">rotateX(-88° → 0°)</span>
                    </div>
                    <div className="between" style={{ fontSize: 12.5, marginTop: 6 }}>
                      <span className="muted">Stagger offset</span>
                      <span className="mono">+95ms leaf 2</span>
                    </div>
                  </div>

                  {/* Second cascading leaf */}
                  <div className="bifold-leaf bifold-leaf-2">
                    <div className="bifold-shadow" />
                    <div className="between">
                      <span style={{ fontSize: 12.5, color: 'var(--ori-ink-secondary)' }}>
                        Ready to ship across Web &amp; iOS
                      </span>
                      <span className="ori-badge ori-badge-accent">
                        <Check size={11} /> Verified
                      </span>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>

        {/* 2. SPECULAR 3D SHEET FLIP */}
        <div className="ori-sheet demo-card">
          <div className="demo-card-head">
            <div>
              <h3>Specular Sheet Flip</h3>
              <p>Turn a card over in 3D space with a light sheen sweeping across the paper face.</p>
            </div>
            <span className="ori-badge ori-badge-accent">Sheet Flip</span>
          </div>

          <div className="demo-stage">
            <div className="flip-scene">
              <div
                className="flip-card"
                data-flipped={flipped}
                onClick={() => setFlipped((f) => !f)}
                role="button"
                tabIndex={0}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    setFlipped((f) => !f);
                  }
                }}
                aria-label="Flip card between front summary and back token spec"
              >
                {/* Front Face */}
                <div className="flip-face flip-front">
                  <div className="flip-sheen" />
                  <div className="between">
                    <span className="pill-tag">
                      <span className="signal-dot" />
                      Front · Summary
                    </span>
                    <span className="mono muted" style={{ fontSize: 11 }}>
                      Tap to flip
                    </span>
                  </div>
                  <div style={{ marginTop: 14 }}>
                    <div style={{ fontSize: 22, fontWeight: 600, letterSpacing: '-0.03em' }}>
                      98.4%
                    </div>
                    <div className="muted" style={{ fontSize: 12.5 }}>
                      60fps frame stability across 3D crease transitions
                    </div>
                  </div>
                  <div className="between" style={{ marginTop: 14, fontSize: 12 }}>
                    <span className="muted">GPU composited transforms</span>
                    <RotateCw size={14} className="muted" />
                  </div>
                </div>

                {/* Back Face */}
                <div className="flip-face flip-back">
                  <div className="flip-sheen" />
                  <div className="between">
                    <span className="ori-badge ori-badge-accent">Back · Token Spec</span>
                    <RotateCw size={14} className="muted" />
                  </div>
                  <div className="flip-spec-list">
                    <div className="between">
                      <span className="muted">perspective</span>
                      <span className="mono">1200px</span>
                    </div>
                    <div className="between">
                      <span className="muted">rotation</span>
                      <span className="mono">rotateY(180deg)</span>
                    </div>
                    <div className="between">
                      <span className="muted">easing</span>
                      <span className="mono">spatial-spring</span>
                    </div>
                  </div>
                  <div className="muted" style={{ fontSize: 11.5, marginTop: 8 }}>
                    Tap anywhere on the sheet to turn back
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>

        {/* 3. FAN-OUT ACTION DECK */}
        <div className="ori-sheet demo-card">
          <div className="demo-card-head">
            <div>
              <h3>Fanned Paper Action Deck</h3>
              <p>Stacked paper slips fan out in a staggered cascade—ideal for quick capture.</p>
            </div>
            <span className="ori-badge ori-badge-accent">Fan Deck</span>
          </div>

          <div className="demo-stage">
            <div className="fan-arena">
              <div className="fan-deck" data-open={fanOpen}>
                {[
                  { icon: FileText, label: 'New Note', shortcut: 'N' },
                  { icon: Camera, label: 'Scan Paper', shortcut: 'S' },
                  { icon: Mic, label: 'Voice Memo', shortcut: 'V' },
                  { icon: Bookmark, label: 'Clip Link', shortcut: 'L' },
                ].map((item, idx) => {
                  const Icon = item.icon;
                  return (
                    <button
                      key={item.label}
                      type="button"
                      className="fan-slip"
                      style={{ ['--i' as string]: idx }}
                      onClick={() => {
                        setFanPicked(`Selected "${item.label}" from the fanned deck`);
                        setFanOpen(false);
                      }}
                    >
                      <span className="row" style={{ gap: 8 }}>
                        <Icon size={14} />
                        <strong>{item.label}</strong>
                      </span>
                      <span className="ori-kbd">{item.shortcut}</span>
                    </button>
                  );
                })}
              </div>

              <div className="between" style={{ width: '100%', marginTop: 12 }}>
                <span className="muted" style={{ fontSize: 12 }}>
                  {fanPicked}
                </span>
                <button
                  type="button"
                  className="ori-btn ori-btn-primary ori-btn-sm"
                  onClick={() => setFanOpen((o) => !o)}
                  aria-expanded={fanOpen}
                >
                  <Plus
                    size={14}
                    style={{
                      transform: fanOpen ? 'rotate(45deg)' : 'rotate(0deg)',
                      transition: 'transform 260ms var(--ori-ease-spatial)',
                    }}
                  />
                  {fanOpen ? 'Fold Deck' : 'Fan Out'}
                </button>
              </div>
            </div>
          </div>
        </div>

        {/* 4. SPINE-HINGED SIDE SHEET (BASE UI DIALOG) */}
        <div className="ori-sheet demo-card">
          <div className="demo-card-head">
            <div>
              <h3>Spine-Hinged Side Sheet</h3>
              <p>A Base UI Dialog that unfolds from the screen edge like a book flap.</p>
            </div>
            <span className="ori-badge ori-badge-accent">Edge Fold</span>
          </div>

          <div className="demo-stage" style={{ justifyContent: 'space-between', minHeight: 204 }}>
            <p style={{ margin: 0, fontSize: 13, color: 'var(--ori-ink-secondary)', lineHeight: 1.6 }}>
              Instead of a flat slide-in drawer, this side inspector pivots from the right viewport
              spine (<code>rotateY(-28deg) → 0°</code>) with an internal crease shadow that lifts
              as it flattens out.
            </p>

            <div className="ori-sheet-lifted between" style={{ padding: '12px 14px' }}>
              <span className="muted" style={{ fontSize: 12 }}>
                {sideNote}
              </span>
              <Dialog.Root>
                <Dialog.Trigger className="ori-btn ori-btn-primary ori-btn-sm">
                  <PanelRight size={13} /> Unfold Side Sheet
                </Dialog.Trigger>
                <Dialog.Portal>
                  <Dialog.Backdrop className="ori-dialog-backdrop" />
                  <Dialog.Popup className="ori-side-sheet">
                    <div className="ori-side-spine-shadow" />
                    <div className="between" style={{ marginBottom: 16 }}>
                      <span className="pill-tag">
                        <span className="signal-dot" />
                        Side Inspector
                      </span>
                      <Dialog.Close className="ori-btn ori-btn-ghost ori-btn-sm" aria-label="Close">
                        <X size={15} />
                      </Dialog.Close>
                    </div>
                    <Dialog.Title className="ori-dialog-title" style={{ marginTop: 0 }}>
                      Book-Flap Sheet
                    </Dialog.Title>
                    <Dialog.Description className="ori-dialog-desc">
                      Anchored to the right edge with <code>transform-origin: right center</code> so
                      opening feels like unfolding an architectural blueprint flap.
                    </Dialog.Description>

                    <div style={{ display: 'flex', flexDirection: 'column', gap: 12, flex: 1 }}>
                      <div className="ori-sheet" style={{ padding: 14, borderRadius: 10 }}>
                        <div className="mono muted" style={{ fontSize: 10.5, marginBottom: 6 }}>
                          HINGE PROPERTIES
                        </div>
                        <div className="between" style={{ fontSize: 12.5, marginBottom: 4 }}>
                          <span className="muted">Origin</span>
                          <span className="mono">right center</span>
                        </div>
                        <div className="between" style={{ fontSize: 12.5, marginBottom: 4 }}>
                          <span className="muted">Entry angle</span>
                          <span className="mono">rotateY(-32deg)</span>
                        </div>
                        <div className="between" style={{ fontSize: 12.5 }}>
                          <span className="muted">Focus trap</span>
                          <span className="mono">Base UI Dialog</span>
                        </div>
                      </div>

                      <label style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                        <span style={{ fontSize: 12, fontWeight: 500 }}>Quick Status Note</span>
                        <input
                          className="ori-input"
                          value={sideNote}
                          onChange={(e) => setSideNote(e.target.value)}
                        />
                      </label>
                    </div>

                    <div className="between" style={{ paddingTop: 14, borderTop: '1px solid var(--ori-crease)' }}>
                      <span className="mono muted" style={{ fontSize: 11 }}>
                        Esc to fold shut
                      </span>
                      <Dialog.Close className="ori-btn ori-btn-primary ori-btn-sm">
                        Fold Shut
                      </Dialog.Close>
                    </div>
                  </Dialog.Popup>
                </Dialog.Portal>
              </Dialog.Root>
            </div>
          </div>
        </div>

        {/* 5. PLEATED FOLDING TOAST STACK */}
        <div className="ori-sheet demo-card">
          <div className="demo-card-head">
            <div>
              <h3>Pleated Toast Stack</h3>
              <p>Notifications unfold from a bottom crease and stack into crisp paper layers.</p>
            </div>
            <span className="ori-badge ori-badge-accent">Toasts</span>
          </div>

          <div className="demo-stage" style={{ gap: 14 }}>
            <div className="toast-stage">
              {toasts.length === 0 ? (
                <div className="muted" style={{ fontSize: 12.5, textAlign: 'center', padding: 24 }}>
                  All slips folded away. Tap below to unfold a new toast.
                </div>
              ) : (
                toasts.map((t, idx) => (
                  <div
                    key={t.id}
                    className="ori-toast-slip"
                    data-leaving={t.leaving ? 'true' : 'false'}
                    style={{ ['--depth' as string]: idx }}
                  >
                    <div className="row" style={{ gap: 10, flexWrap: 'nowrap' }}>
                      <span className="toast-icon">
                        <Bell size={13} />
                      </span>
                      <div style={{ minWidth: 0 }}>
                        <div style={{ fontSize: 13, fontWeight: 600, letterSpacing: '-0.01em' }}>
                          {t.title}
                        </div>
                        <div className="muted" style={{ fontSize: 11.5 }}>
                          {t.detail}
                        </div>
                      </div>
                    </div>
                    <button
                      type="button"
                      className="ori-btn ori-btn-ghost ori-btn-sm"
                      style={{ padding: '0 6px' }}
                      onClick={() => dismissToast(t.id)}
                      aria-label="Dismiss notification"
                    >
                      <X size={13} />
                    </button>
                  </div>
                ))
              )}
            </div>

            <div className="between">
              <span className="mono muted" style={{ fontSize: 11 }}>
                {toasts.length}/3 active slips
              </span>
              <button
                type="button"
                className="ori-btn ori-btn-primary ori-btn-sm"
                onClick={triggerToast}
              >
                <Send size={12} /> Unfold Toast
              </button>
            </div>
          </div>
        </div>

        {/* 6. 3D PAGE / VIEW TRANSITION EXPLORER */}
        <div className="ori-sheet demo-card">
          <div className="demo-card-head">
            <div>
              <h3>View &amp; Route Transitions</h3>
              <p>Compare three Origami page-turn styles between app views.</p>
            </div>
            <span className="ori-badge ori-badge-accent">Route Fold</span>
          </div>

          <div className="demo-stage" style={{ gap: 12 }}>
            {/* Style selector */}
            <div className="control-group" style={{ width: '100%', display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)' }}>
              {(
                [
                  ['unfold', 'Crease Unfold'],
                  ['book', 'Book Turn'],
                  ['parallax', 'Board Slide'],
                ] as [RouteStyle, string][]
              ).map(([id, label]) => (
                <button
                  key={id}
                  type="button"
                  className="seg-btn"
                  style={{ justifyContent: 'center' }}
                  data-active={routeStyle === id}
                  onClick={() => setRouteStyle(id)}
                >
                  {label}
                </button>
              ))}
            </div>

            {/* Mini app viewport with animated route switch */}
            <div className="route-viewport">
              <div key={`${route}-${routeStyle}`} className={`route-sheet route-anim-${routeStyle}`}>
                {route === 'overview' && (
                  <>
                    <div className="between">
                      <span className="row" style={{ gap: 6, fontWeight: 600, fontSize: 13.5 }}>
                        <LayoutGrid size={14} /> Overview Sheet
                      </span>
                      <span className="ori-badge">01 / 03</span>
                    </div>
                    <p className="muted" style={{ margin: '8px 0 0', fontSize: 12.5, lineHeight: 1.55 }}>
                      Clean primary canvas with subtle top-crease entrance. Tap Activity or Settings
                      below to feel the transition.
                    </p>
                  </>
                )}
                {route === 'activity' && (
                  <>
                    <div className="between">
                      <span className="row" style={{ gap: 6, fontWeight: 600, fontSize: 13.5 }}>
                        <Activity size={14} /> Activity Feed
                      </span>
                      <span className="ori-badge">02 / 03</span>
                    </div>
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 6, marginTop: 8 }}>
                      <div className="between" style={{ fontSize: 12 }}>
                        <span>Design tokens pushed</span>
                        <span className="mono muted">2m ago</span>
                      </div>
                      <div className="between" style={{ fontSize: 12 }}>
                        <span>Fold spring tuned to 360ms</span>
                        <span className="mono muted">18m ago</span>
                      </div>
                    </div>
                  </>
                )}
                {route === 'settings' && (
                  <>
                    <div className="between">
                      <span className="row" style={{ gap: 6, fontWeight: 600, fontSize: 13.5 }}>
                        <Sliders size={14} /> Sheet Preferences
                      </span>
                      <span className="ori-badge">03 / 03</span>
                    </div>
                    <p className="muted" style={{ margin: '8px 0 0', fontSize: 12.5, lineHeight: 1.55 }}>
                      Every route transition honors the global <b>Crisp / Gentle / Reduced</b>{' '}
                      motion toggle automatically.
                    </p>
                  </>
                )}
              </div>

              {/* Bottom nav tabs */}
              <div className="route-nav">
                {(
                  [
                    ['overview', 'Overview', LayoutGrid],
                    ['activity', 'Activity', Activity],
                    ['settings', 'Settings', Sliders],
                  ] as [RouteId, string, typeof LayoutGrid][]
                ).map(([id, label, Icon]) => (
                  <button
                    key={id}
                    type="button"
                    className="route-nav-btn"
                    data-active={route === id}
                    onClick={() => setRoute(id)}
                  >
                    <Icon size={13} />
                    <span>{label}</span>
                  </button>
                ))}
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}
