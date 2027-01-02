import React, { useEffect, useState } from 'react';
import {
  applyOrigamiTheme,
  OrigamiButton,
  OrigamiPopover,
  OrigamiSheet,
  type OrigamiMood,
  type OrigamiMotion,
  type OrigamiTheme,
} from '@kiln/design-system';
import { Sun, Moon, Layers, SlidersHorizontal, ArrowLeft } from 'lucide-react';
import { FoldLab } from './FoldLab';
import { TransitionsShowcase } from './TransitionsShowcase';
import { ComponentShowcase } from './ComponentShowcase';
import { AtelierPreview } from './AtelierPreview';

const MOOD_META: Record<OrigamiMood, { label: string; dot: string }> = {
  mono: { label: 'Monochrome', dot: '#18181b' },
  cobalt: { label: 'Cobalt', dot: '#2563eb' },
  jade: { label: 'Jade', dot: '#0f766e' },
};

export function App() {
  const [theme, setTheme] = useState<OrigamiTheme>('light');
  const [mood, setMood] = useState<OrigamiMood>('mono');
  const [motion, setMotion] = useState<OrigamiMotion>('crisp');

  useEffect(() => {
    applyOrigamiTheme({ theme, mood, motion });
  }, [theme, mood, motion]);

  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="topbar-inner">
          <div className="brand-mark">
            <div className="origami-logo" aria-hidden="true">
              <svg width="15" height="15" viewBox="0 0 16 16" fill="none">
                <path
                  d="M2.5 3.5L9.5 1.5L13.5 5.5V13.5L6.5 14.5L2.5 11.5V3.5Z"
                  stroke="currentColor"
                  strokeWidth="1.5"
                  strokeLinejoin="round"
                />
                <path
                  d="M9.5 1.5V5.5H13.5"
                  stroke="currentColor"
                  strokeWidth="1.5"
                  strokeLinejoin="round"
                />
              </svg>
            </div>
            <div className="brand-title">
              <strong>Origami</strong>
              <span>Design System</span>
            </div>
          </div>

          {/* Desktop inline controls */}
          <div className="topbar-controls desktop-only">
            <div className="control-group" role="group" aria-label="Color mood">
              {(['mono', 'cobalt', 'jade'] as OrigamiMood[]).map((m) => (
                <button
                  key={m}
                  type="button"
                  className="seg-btn"
                  data-active={mood === m}
                  onClick={() => setMood(m)}
                >
                  <span className="swatch-dot" style={{ background: MOOD_META[m].dot }} />
                  {MOOD_META[m].label}
                </button>
              ))}
            </div>

            <div className="control-group" role="group" aria-label="Motion preset">
              <button
                type="button"
                className="seg-btn"
                data-active={motion === 'crisp'}
                onClick={() => setMotion('crisp')}
              >
                Crisp Fold
              </button>
              <button
                type="button"
                className="seg-btn"
                data-active={motion === 'gentle'}
                onClick={() => setMotion('gentle')}
              >
                Gentle
              </button>
              <button
                type="button"
                className="seg-btn"
                data-active={motion === 'reduced'}
                onClick={() => setMotion('reduced')}
              >
                Reduced
              </button>
            </div>

            <div className="control-group" role="group" aria-label="Color theme">
              <button
                type="button"
                className="seg-btn"
                data-active={theme === 'light'}
                onClick={() => setTheme('light')}
                aria-label="Light mode"
              >
                <Sun size={13} /> Light
              </button>
              <button
                type="button"
                className="seg-btn"
                data-active={theme === 'dark'}
                onClick={() => setTheme('dark')}
                aria-label="Dark mode"
              >
                <Moon size={13} /> Dark
              </button>
            </div>
          </div>

          {/* Mobile compact single-row controls */}
          <div className="mobile-controls mobile-only">
            <OrigamiPopover.Root>
              <OrigamiPopover.Trigger
                className="ori-btn ori-btn-sm"
                aria-label="Customize theme and motion"
              >
                <span className="swatch-dot" style={{ background: MOOD_META[mood].dot }} />
                <SlidersHorizontal size={13} />
                <span>Style</span>
              </OrigamiPopover.Trigger>
              <OrigamiPopover.Content align="end" className="mobile-style-popover">
                <div className="mobile-pop-section">
                  <span className="mobile-pop-label">Color Mood</span>
                  <div className="control-group mobile-full-group">
                    {(['mono', 'cobalt', 'jade'] as OrigamiMood[]).map((m) => (
                      <button
                        key={m}
                        type="button"
                        className="seg-btn"
                        data-active={mood === m}
                        onClick={() => setMood(m)}
                      >
                        <span className="swatch-dot" style={{ background: MOOD_META[m].dot }} />
                        {m === 'mono' ? 'Mono' : MOOD_META[m].label}
                      </button>
                    ))}
                  </div>
                </div>

                <div className="mobile-pop-section">
                  <span className="mobile-pop-label">Fold Physics</span>
                  <div className="control-group mobile-full-group">
                    <button
                      type="button"
                      className="seg-btn"
                      data-active={motion === 'crisp'}
                      onClick={() => setMotion('crisp')}
                    >
                      Crisp
                    </button>
                    <button
                      type="button"
                      className="seg-btn"
                      data-active={motion === 'gentle'}
                      onClick={() => setMotion('gentle')}
                    >
                      Gentle
                    </button>
                    <button
                      type="button"
                      className="seg-btn"
                      data-active={motion === 'reduced'}
                      onClick={() => setMotion('reduced')}
                    >
                      Reduced
                    </button>
                  </div>
                </div>
              </OrigamiPopover.Content>
            </OrigamiPopover.Root>

            <OrigamiButton
              size="sm"
              onClick={() => setTheme((t) => (t === 'light' ? 'dark' : 'light'))}
              aria-label={`Switch to ${theme === 'light' ? 'dark' : 'light'} mode`}
            >
              {theme === 'light' ? <Moon size={13} /> : <Sun size={13} />}
              <span>{theme === 'light' ? 'Dark' : 'Light'}</span>
            </OrigamiButton>
          </div>
        </div>
      </header>

      <main className="main-container">
        <section className="hero-grid">
          <OrigamiSheet className="hero-copy">
            <div>
              <span className="pill-tag">
                <span className="signal-dot" />
                @kiln/design-system · v1.0
              </span>
              <h1 className="hero-title">
                Modern interfaces with the <span>quiet geometry</span> of folded paper.
              </h1>
              <p className="hero-lead">
                The owned design system behind <strong>Origami OS</strong>: a single token source
                compiling to <strong>@base-ui/react</strong> web components, WebView plugin CSS, and
                Android Jetpack Compose with purposeful 3D folding motion.
              </p>
            </div>

            <div className="hero-pillars">
              <div className="pillar-item">
                <span>Web Primitives</span>
                <strong>Base UI 1.10</strong>
              </div>
              <div className="pillar-item">
                <span>Native OS</span>
                <strong>Jetpack Compose</strong>
              </div>
              <div className="pillar-item">
                <span>Motion</span>
                <strong>3D Crease</strong>
              </div>
            </div>
          </OrigamiSheet>

          <FoldLab />
        </section>

        <TransitionsShowcase />

        <ComponentShowcase />

        <AtelierPreview />

        <footer
          className="between"
          style={{
            paddingTop: 22,
            borderTop: '1px solid var(--ori-crease)',
            fontSize: 12,
            color: 'var(--ori-ink-muted)',
            flexWrap: 'wrap',
          }}
        >
          <span className="row" style={{ gap: 8 }}>
            <Layers size={13} />
            Origami Design System · Owned in HEJI monorepo (@kiln/design-system)
          </span>
          <a
            href="../"
            className="row mono"
            style={{ gap: 5, fontSize: 11.5, textDecoration: 'none', color: 'var(--ori-ink-secondary)' }}
          >
            <ArrowLeft size={12} /> Back to Kiln docs
          </a>
        </footer>
      </main>
    </div>
  );
}
