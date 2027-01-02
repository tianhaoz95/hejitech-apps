import React, { useState } from 'react';
import { Accordion } from '@base-ui/react/accordion';
import { Dialog } from '@base-ui/react/dialog';
import { Popover } from '@base-ui/react/popover';
import { Tabs } from '@base-ui/react/tabs';
import { Menu } from '@base-ui/react/menu';
import { Select } from '@base-ui/react/select';
import { Switch } from '@base-ui/react/switch';
import { Slider } from '@base-ui/react/slider';
import { Checkbox } from '@base-ui/react/checkbox';
import { Tooltip } from '@base-ui/react/tooltip';
import {
  ChevronDown,
  Check,
  Sparkles,
  Plus,
  MoreHorizontal,
  SlidersHorizontal,
  X,
  Scissors,
  Copy,
  Download,
  Trash2,
} from 'lucide-react';

const PAPER_FINISHES = [
  { value: 'studio-matte', label: 'Studio Matte 180gsm' },
  { value: 'gallery-crisp', label: 'Gallery Crisp 240gsm' },
  { value: 'archival-cotton', label: 'Archival Cotton 300gsm' },
  { value: 'carbon-obsidian', label: 'Obsidian Carbon Board' },
];

export function ComponentShowcase() {
  const [finish, setFinish] = useState<string>('studio-matte');
  const [lastAction, setLastAction] = useState<string>('Open menu to trigger an action');
  const [creaseDepth, setCreaseDepth] = useState<number>(65);
  const [hapticFold, setHapticFold] = useState<boolean>(true);
  const [ambientLight, setAmbientLight] = useState<boolean>(true);
  const [sheetName, setSheetName] = useState<string>('Q1 Interface Architecture');
  const [createdMsg, setCreatedMsg] = useState<string>('');

  return (
    <Tooltip.Provider delay={160}>
      <section>
        <div className="section-head">
          <div>
            <span className="pill-tag">
              <span className="signal-dot" />
              @base-ui/react 1.10
            </span>
            <h2>Sculpted Base UI Components</h2>
          </div>
          <p>
            Headless accessibility from <code>@base-ui/react</code> paired with contemporary
            gallery-white surfaces, whisper-thin hairlines, and 3D crease transitions driven by{' '}
            <code>[data-starting-style]</code>.
          </p>
        </div>

        <div className="showcase-grid">
          {/* 1. ACCORDION */}
          <div className="ori-sheet demo-card">
            <div className="demo-card-head">
              <div>
                <h3>Pleated Accordion</h3>
                <p>3D top-hinge unfold with synchronized valley shading.</p>
              </div>
              <span className="ori-badge ori-badge-accent">Accordion</span>
            </div>

            <div className="demo-stage">
              <Accordion.Root className="ori-accordion" defaultValue={['surfaces']}>
                <Accordion.Item value="surfaces" className="ori-accordion-item">
                  <Accordion.Header className="ori-accordion-header">
                    <Accordion.Trigger className="ori-accordion-trigger">
                      <span>Architectural Paper Surfaces</span>
                      <ChevronDown size={15} className="ori-accordion-chevron" />
                    </Accordion.Trigger>
                  </Accordion.Header>
                  <Accordion.Panel className="ori-accordion-panel">
                    <div className="ori-accordion-fold-leaf">
                      Clean studio neutrals and hairline borders create unmistakable physical
                      hierarchy—modern and crisp without vintage texture noise or skeuomorphic
                      clutter.
                    </div>
                  </Accordion.Panel>
                </Accordion.Item>

                <Accordion.Item value="motion" className="ori-accordion-item">
                  <Accordion.Header className="ori-accordion-header">
                    <Accordion.Trigger className="ori-accordion-trigger">
                      <span>Spatial vs. Effects Motion Split</span>
                      <ChevronDown size={15} className="ori-accordion-chevron" />
                    </Accordion.Trigger>
                  </Accordion.Header>
                  <Accordion.Panel className="ori-accordion-panel">
                    <div className="ori-accordion-fold-leaf">
                      Fold rotation uses a crisp elastic spatial curve while directional crease
                      shadows use a critically damped curve so light settles smoothly with zero
                      flicker.
                    </div>
                  </Accordion.Panel>
                </Accordion.Item>

                <Accordion.Item value="a11y" className="ori-accordion-item">
                  <Accordion.Header className="ori-accordion-header">
                    <Accordion.Trigger className="ori-accordion-trigger">
                      <span>Zero-Override Base UI Primitives</span>
                      <ChevronDown size={15} className="ori-accordion-chevron" />
                    </Accordion.Trigger>
                  </Accordion.Header>
                  <Accordion.Panel className="ori-accordion-panel">
                    <div className="ori-accordion-fold-leaf">
                      Built directly on <code>@base-ui/react/accordion</code> with full keyboard
                      navigation, ARIA roles, and automatic <code>--accordion-panel-height</code>.
                    </div>
                  </Accordion.Panel>
                </Accordion.Item>
              </Accordion.Root>
            </div>
          </div>

          {/* 2. DIALOG + POPOVER */}
          <div className="ori-sheet demo-card">
            <div className="demo-card-head">
              <div>
                <h3>Unfolding Dialog &amp; Flap Popover</h3>
                <p>Perspective sheet entrances over a soft frosted backdrop.</p>
              </div>
              <span className="ori-badge ori-badge-accent">Dialog · Popover</span>
            </div>

            <div className="demo-stage" style={{ gap: 16 }}>
              <div className="row">
                <Dialog.Root>
                  <Dialog.Trigger className="ori-btn ori-btn-primary">
                    <Plus size={14} /> New Sheet Dialog
                  </Dialog.Trigger>
                  <Dialog.Portal>
                    <Dialog.Backdrop className="ori-dialog-backdrop" />
                    <Dialog.Popup className="ori-dialog-popup">
                      <div className="between">
                        <span className="pill-tag">
                          <span className="signal-dot" />
                          New Document
                        </span>
                        <Dialog.Close className="ori-btn ori-btn-ghost ori-btn-sm" aria-label="Close">
                          <X size={15} />
                        </Dialog.Close>
                      </div>
                      <Dialog.Title className="ori-dialog-title">Create Workspace Sheet</Dialog.Title>
                      <Dialog.Description className="ori-dialog-desc">
                        Unfolds along a subtle -20° top hinge with focus trapping, Esc dismissal,
                        and zero layout shift via Base UI Dialog.
                      </Dialog.Description>

                      <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                        <label style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                          <span style={{ fontSize: 12, fontWeight: 500 }}>Title</span>
                          <input
                            className="ori-input"
                            value={sheetName}
                            onChange={(e) => setSheetName(e.target.value)}
                          />
                        </label>
                        <hr className="ori-crease-line" style={{ margin: '4px 0' }} />
                        <div className="between">
                          <span className="mono muted" style={{ fontSize: 11 }}>
                            {PAPER_FINISHES.find((f) => f.value === finish)?.label}
                          </span>
                          <div className="row">
                            <Dialog.Close className="ori-btn ori-btn-ghost">Cancel</Dialog.Close>
                            <Dialog.Close
                              className="ori-btn ori-btn-primary"
                              onClick={() => setCreatedMsg(`Created "${sheetName || 'Untitled'}"`)}
                            >
                              Create
                            </Dialog.Close>
                          </div>
                        </div>
                      </div>
                    </Dialog.Popup>
                  </Dialog.Portal>
                </Dialog.Root>

                <Popover.Root>
                  <Popover.Trigger className="ori-btn">
                    <SlidersHorizontal size={14} /> Crease Spec
                  </Popover.Trigger>
                  <Popover.Portal>
                    <Popover.Positioner sideOffset={8} className="ori-popup-positioner">
                      <Popover.Popup className="ori-flap-popup ori-popover-popup">
                        <div className="between" style={{ marginBottom: 6 }}>
                          <Popover.Title style={{ margin: 0, fontSize: 13.5, fontWeight: 600 }}>
                            Hinged Popover
                          </Popover.Title>
                          <span className="ori-badge">-24° → 0°</span>
                        </div>
                        <Popover.Description
                          style={{
                            margin: '0 0 12px',
                            fontSize: 12.5,
                            color: 'var(--ori-ink-secondary)',
                            lineHeight: 1.55,
                          }}
                        >
                          Anchored directly to Base UI&apos;s computed{' '}
                          <code>--transform-origin</code> so the flap always unfolds cleanly from
                          its trigger edge.
                        </Popover.Description>
                        <div className="between">
                          <span className="mono muted" style={{ fontSize: 11 }}>
                            360ms spatial
                          </span>
                          <Popover.Close className="ori-btn ori-btn-sm">Done</Popover.Close>
                        </div>
                      </Popover.Popup>
                    </Popover.Positioner>
                  </Popover.Portal>
                </Popover.Root>
              </div>

              {createdMsg && (
                <div
                  className="ori-sheet-lifted between"
                  style={{ padding: '10px 14px', fontSize: 12.5 }}
                >
                  <span className="row" style={{ gap: 7 }}>
                    <Sparkles size={13} style={{ color: 'var(--ori-signal)' }} />
                    {createdMsg}
                  </span>
                  <button
                    type="button"
                    className="ori-btn ori-btn-ghost ori-btn-sm"
                    onClick={() => setCreatedMsg('')}
                  >
                    Dismiss
                  </button>
                </div>
              )}

              <div className="ori-sheet-lifted" style={{ padding: '16px 18px' }}>
                <div className="between" style={{ marginBottom: 6 }}>
                  <span style={{ fontSize: 13, fontWeight: 600 }}>Directional Edge Physics</span>
                  <span className="ori-badge">1px hairline</span>
                </div>
                <p style={{ margin: 0, fontSize: 12.5, color: 'var(--ori-ink-secondary)', lineHeight: 1.6 }}>
                  Every overlay enters along a subtle physical fold vector paired with a soft
                  specular edge highlight—feeling tactile and unmistakable without slowing you down.
                </p>
              </div>
            </div>
          </div>

          {/* 3. TABS */}
          <div className="ori-sheet demo-card">
            <div className="demo-card-head">
              <div>
                <h3>Layered Segmented Tabs</h3>
                <p>Spring-sliding tab indicator paired with a crisp sheet-flip reveal.</p>
              </div>
              <span className="ori-badge ori-badge-accent">Tabs</span>
            </div>

            <div className="demo-stage">
              <Tabs.Root defaultValue="material">
                <Tabs.List className="ori-tabs-list">
                  <Tabs.Tab value="material" className="ori-tab">
                    Material
                  </Tabs.Tab>
                  <Tabs.Tab value="motion" className="ori-tab">
                    Motion
                  </Tabs.Tab>
                  <Tabs.Tab value="tokens" className="ori-tab">
                    Tokens
                  </Tabs.Tab>
                  <Tabs.Indicator className="ori-tabs-indicator" />
                </Tabs.List>

                <Tabs.Panel value="material" className="ori-tabs-panel">
                  <div className="between" style={{ marginBottom: 6 }}>
                    <strong style={{ fontSize: 13.5 }}>Modern Gallery Cardstock</strong>
                    <span className="ori-badge">Crisp Neutral</span>
                  </div>
                  <p style={{ margin: 0, fontSize: 13, color: 'var(--ori-ink-secondary)' }}>
                    Pristine studio white in light mode and matte obsidian carbon in dark mode—pure
                    geometric clarity inspired by contemporary Japanese industrial design.
                  </p>
                </Tabs.Panel>

                <Tabs.Panel value="motion" className="ori-tabs-panel">
                  <div className="between" style={{ marginBottom: 6 }}>
                    <strong style={{ fontSize: 13.5 }}>Subtle Sheet-Turn Transitions</strong>
                    <span className="ori-badge">360ms Spatial</span>
                  </div>
                  <p style={{ margin: 0, fontSize: 13, color: 'var(--ori-ink-secondary)' }}>
                    Try switching <b>Crisp Fold</b>, <b>Gentle</b>, and <b>Reduced</b> in the top
                    bar to feel how every component honors your global motion token.
                  </p>
                </Tabs.Panel>

                <Tabs.Panel value="tokens" className="ori-tabs-panel">
                  <div className="between" style={{ marginBottom: 6 }}>
                    <strong style={{ fontSize: 13.5 }}>W3C Token Ready</strong>
                    <span className="ori-badge">Multi-Platform</span>
                  </div>
                  <p style={{ margin: 0, fontSize: 13, color: 'var(--ori-ink-secondary)' }}>
                    Because Base UI is unstyled, Origami&apos;s semantic variables cleanly power
                    web components, SwiftUI, and Jetpack Compose from one source of truth.
                  </p>
                </Tabs.Panel>
              </Tabs.Root>
            </div>
          </div>

          {/* 4. MENU + SELECT */}
          <div className="ori-sheet demo-card">
            <div className="demo-card-head">
              <div>
                <h3>Hinged Select &amp; Command Menu</h3>
                <p>Typeahead keyboard selection with flap-unfold entrances.</p>
              </div>
              <span className="ori-badge ori-badge-accent">Menu · Select</span>
            </div>

            <div className="demo-stage" style={{ gap: 14 }}>
              <div className="row">
                <Select.Root
                  value={finish}
                  onValueChange={(v) => {
                    if (v) setFinish(v);
                  }}
                >
                  <Select.Trigger className="ori-select-trigger" aria-label="Paper finish">
                    <Select.Value>
                      {(val) => PAPER_FINISHES.find((f) => f.value === val)?.label ?? 'Choose finish'}
                    </Select.Value>
                    <Select.Icon>
                      <ChevronDown size={14} className="muted" />
                    </Select.Icon>
                  </Select.Trigger>
                  <Select.Portal>
                    <Select.Positioner sideOffset={6} className="ori-popup-positioner">
                      <Select.Popup className="ori-flap-popup ori-select-popup">
                        {PAPER_FINISHES.map((item) => (
                          <Select.Item
                            key={item.value}
                            value={item.value}
                            className="ori-select-item"
                          >
                            <Select.ItemText>{item.label}</Select.ItemText>
                            <Select.ItemIndicator>
                              <Check size={14} />
                            </Select.ItemIndicator>
                          </Select.Item>
                        ))}
                      </Select.Popup>
                    </Select.Positioner>
                  </Select.Portal>
                </Select.Root>

                <Menu.Root>
                  <Menu.Trigger className="ori-btn">
                    <MoreHorizontal size={15} /> Actions
                  </Menu.Trigger>
                  <Menu.Portal>
                    <Menu.Positioner sideOffset={6} className="ori-popup-positioner">
                      <Menu.Popup className="ori-flap-popup ori-menu-popup">
                        <Menu.Item
                          className="ori-menu-item"
                          onClick={() => setLastAction('Split plane along horizontal crease')}
                        >
                          <span className="row" style={{ gap: 8 }}>
                            <Scissors size={13} /> Crease &amp; Split
                          </span>
                          <span className="ori-kbd">⌘F</span>
                        </Menu.Item>
                        <Menu.Item
                          className="ori-menu-item"
                          onClick={() => setLastAction('Duplicated sheet to lifted plane')}
                        >
                          <span className="row" style={{ gap: 8 }}>
                            <Copy size={13} /> Duplicate Sheet
                          </span>
                          <span className="ori-kbd">⌘D</span>
                        </Menu.Item>
                        <Menu.Item
                          className="ori-menu-item"
                          onClick={() => setLastAction('Exported origami.tokens.json')}
                        >
                          <span className="row" style={{ gap: 8 }}>
                            <Download size={13} /> Export Tokens
                          </span>
                          <span className="ori-kbd">⌘E</span>
                        </Menu.Item>
                        <Menu.Separator className="ori-menu-sep" />
                        <Menu.Item
                          className="ori-menu-item"
                          onClick={() => setLastAction('Moved sheet to archive')}
                          style={{ color: 'var(--ori-signal)' }}
                        >
                          <span className="row" style={{ gap: 8 }}>
                            <Trash2 size={13} /> Archive
                          </span>
                          <span className="ori-kbd">⌫</span>
                        </Menu.Item>
                      </Menu.Popup>
                    </Menu.Positioner>
                  </Menu.Portal>
                </Menu.Root>
              </div>

              <div
                className="ori-sheet-lifted between"
                style={{ padding: '10px 14px', fontSize: 12.5, color: 'var(--ori-ink-secondary)' }}
              >
                <span>{lastAction}</span>
                <span className="mono muted" style={{ fontSize: 11 }}>
                  {finish}
                </span>
              </div>
            </div>
          </div>

          {/* 5. TACTILE CONTROLS */}
          <div className="ori-sheet demo-card">
            <div className="demo-card-head">
              <div>
                <h3>Precision Controls &amp; Tooltips</h3>
                <p>Pill switches, focus-ring sliders, ink checkboxes, and flip-down tooltips.</p>
              </div>
              <span className="ori-badge ori-badge-accent">Controls</span>
            </div>

            <div className="demo-stage" style={{ gap: 14 }}>
              <div className="between">
                <div>
                  <div style={{ fontSize: 13, fontWeight: 500 }}>Spatial Fold Transitions</div>
                  <div className="muted" style={{ fontSize: 12 }}>
                    Enable 3D perspective hinges on overlays
                  </div>
                </div>
                <Switch.Root
                  className="ori-switch"
                  checked={hapticFold}
                  onCheckedChange={setHapticFold}
                  aria-label="Spatial fold transitions"
                >
                  <Switch.Thumb className="ori-switch-thumb" />
                </Switch.Root>
              </div>

              <hr className="ori-crease-line" />

              <Slider.Root
                className="ori-slider-root"
                value={creaseDepth}
                min={0}
                max={100}
                step={5}
                onValueChange={(v) => setCreaseDepth(typeof v === 'number' ? v : v[0])}
              >
                <div className="between" style={{ fontSize: 12.5 }}>
                  <span style={{ fontWeight: 500 }}>Crease Lighting Intensity</span>
                  <span className="mono muted">{creaseDepth}%</span>
                </div>
                <Slider.Control className="ori-slider-control">
                  <Slider.Track className="ori-slider-track">
                    <Slider.Indicator className="ori-slider-indicator" />
                    <Slider.Thumb className="ori-slider-thumb" aria-label="Crease lighting" />
                  </Slider.Track>
                </Slider.Control>
              </Slider.Root>

              <hr className="ori-crease-line" />

              <div className="between">
                <label className="row" style={{ fontSize: 13, cursor: 'pointer', gap: 8 }}>
                  <Checkbox.Root
                    className="ori-checkbox"
                    checked={ambientLight}
                    onCheckedChange={setAmbientLight}
                  >
                    <Checkbox.Indicator>
                      <Check size={12} strokeWidth={2.8} />
                    </Checkbox.Indicator>
                  </Checkbox.Root>
                  Specular edge sheen
                </label>

                <Tooltip.Root>
                  <Tooltip.Trigger className="ori-btn ori-btn-sm">Hover Tooltip</Tooltip.Trigger>
                  <Tooltip.Portal>
                    <Tooltip.Positioner sideOffset={8} className="ori-popup-positioner">
                      <Tooltip.Popup className="ori-tooltip-popup">
                        Flips open smoothly · Base UI Tooltip
                      </Tooltip.Popup>
                    </Tooltip.Positioner>
                  </Tooltip.Portal>
                </Tooltip.Root>
              </div>
            </div>
          </div>

          {/* 6. SURFACE LADDER */}
          <div className="ori-sheet demo-card">
            <div className="demo-card-head">
              <div>
                <h3>5-Tier Elevation System</h3>
                <p>Clean tonal planes that stay crisp in both Studio Light and Obsidian Dark.</p>
              </div>
              <span className="ori-badge ori-badge-accent">Elevation</span>
            </div>

            <div className="surface-ladder">
              {[
                { name: 'Canvas', token: 'canvas', bg: 'var(--ori-canvas)', shadow: 'none' },
                {
                  name: 'Recessed',
                  token: 'recessed',
                  bg: 'var(--ori-sheet-recessed)',
                  shadow: 'var(--ori-shadow-inset)',
                },
                {
                  name: 'Sheet',
                  token: 'sheet',
                  bg: 'var(--ori-sheet)',
                  shadow: 'var(--ori-shadow-sheet)',
                },
                {
                  name: 'Lifted',
                  token: 'lifted',
                  bg: 'var(--ori-sheet-lifted)',
                  shadow: 'var(--ori-shadow-lifted)',
                },
                {
                  name: 'Overlay',
                  token: 'overlay',
                  bg: 'var(--ori-sheet-overlay)',
                  shadow: 'var(--ori-shadow-overlay)',
                },
              ].map((tier, idx) => (
                <div
                  key={tier.name}
                  className="surface-chip"
                  style={{ background: tier.bg, boxShadow: tier.shadow }}
                >
                  <span className="mono muted" style={{ fontSize: 10 }}>
                    0{idx + 1}
                  </span>
                  <div>
                    <strong>{tier.name}</strong>
                    <div>
                      <code>{tier.token}</code>
                    </div>
                  </div>
                </div>
              ))}
            </div>
          </div>
        </div>
      </section>
    </Tooltip.Provider>
  );
}
