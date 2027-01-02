import React, { useState } from 'react';
import { ChevronDown, Plus } from 'lucide-react';
import { OrigamiBadge, OrigamiButton } from './Primitives';

/** Cascading 2-step bifold card: unfolds leaf 1, then leaf 2 along staggered 3D creases. */
export function OrigamiBifoldCard({
  eyebrow,
  title,
  leaf1,
  leaf2,
  defaultOpen = false,
}: {
  eyebrow?: string;
  title: React.ReactNode;
  leaf1: React.ReactNode;
  leaf2: React.ReactNode;
  defaultOpen?: boolean;
}) {
  const [open, setOpen] = useState(defaultOpen);
  return (
    <div className="bifold-wrapper" data-open={open}>
      <button
        type="button"
        className="bifold-head"
        onClick={() => setOpen((v) => !v)}
        aria-expanded={open}
      >
        <div style={{ display: 'flex', flexDirection: 'column', gap: 2, textAlign: 'left' }}>
          {eyebrow && (
            <span className="mono muted" style={{ fontSize: 10.5 }}>
              {eyebrow}
            </span>
          )}
          <strong style={{ fontSize: 14, letterSpacing: '-0.015em' }}>{title}</strong>
        </div>
        <span className="row" style={{ gap: 6 }}>
          <OrigamiBadge>{open ? 'Fold' : 'Unfold'}</OrigamiBadge>
          <ChevronDown size={15} className="bifold-chevron" />
        </span>
      </button>

      <div className="bifold-body">
        <div className="bifold-body-inner">
          <div className="bifold-leaf bifold-leaf-1">
            <div className="bifold-shadow" />
            {leaf1}
          </div>
          <div className="bifold-leaf bifold-leaf-2">
            <div className="bifold-shadow" />
            {leaf2}
          </div>
        </div>
      </div>
    </div>
  );
}

/** 3D Y-axis sheet flip card with a specular light sheen gliding across the paper face. */
export function OrigamiFlipCard({
  front,
  back,
  ariaLabel = 'Flip paper card',
}: {
  front: React.ReactNode;
  back: React.ReactNode;
  ariaLabel?: string;
}) {
  const [flipped, setFlipped] = useState(false);
  return (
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
        aria-label={ariaLabel}
      >
        <div className="flip-face flip-front">
          <div className="flip-sheen" />
          {front}
        </div>
        <div className="flip-face flip-back">
          <div className="flip-sheen" />
          {back}
        </div>
      </div>
    </div>
  );
}

export interface FanActionItem {
  id: string;
  label: string;
  shortcut?: string;
  icon: React.ReactNode;
}

/** Staggered fan-out paper action deck. */
export function OrigamiFanDeck({
  items,
  statusText,
  onSelect,
}: {
  items: FanActionItem[];
  statusText: string;
  onSelect: (item: FanActionItem) => void;
}) {
  const [open, setOpen] = useState(false);
  return (
    <div className="fan-arena">
      <div className="fan-deck" data-open={open}>
        {items.map((item, idx) => (
          <button
            key={item.id}
            type="button"
            className="fan-slip"
            style={{ ['--i' as string]: idx }}
            onClick={() => {
              onSelect(item);
              setOpen(false);
            }}
          >
            <span className="row" style={{ gap: 8 }}>
              {item.icon}
              <strong>{item.label}</strong>
            </span>
            {item.shortcut && <span className="ori-kbd">{item.shortcut}</span>}
          </button>
        ))}
      </div>
      <div className="between" style={{ width: '100%', marginTop: 12 }}>
        <span className="muted" style={{ fontSize: 12 }}>
          {statusText}
        </span>
        <OrigamiButton
          variant="primary"
          size="sm"
          onClick={() => setOpen((o) => !o)}
          aria-expanded={open}
        >
          <Plus
            size={14}
            style={{
              transform: open ? 'rotate(45deg)' : 'rotate(0deg)',
              transition: 'transform 260ms var(--ori-ease-spatial)',
            }}
          />
          {open ? 'Fold Deck' : 'Fan Out'}
        </OrigamiButton>
      </div>
    </div>
  );
}
