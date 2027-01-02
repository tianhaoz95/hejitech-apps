import React from 'react';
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
import { Collapsible } from '@base-ui/react/collapsible';
import { ChevronDown, Check, X } from 'lucide-react';

function cx(...classes: Array<string | false | null | undefined>) {
  return classes.filter(Boolean).join(' ');
}

function mergeBaseClass<S>(base: string, extra?: string | ((state: S) => string | undefined)) {
  if (!extra) return base;
  if (typeof extra === 'function') return (state: S) => cx(base, extra(state));
  return cx(base, extra);
}

export type OrigamiTheme = 'light' | 'dark';
export type OrigamiMood = 'mono' | 'cobalt' | 'jade';
export type OrigamiMotion = 'crisp' | 'gentle' | 'reduced';

export function applyOrigamiTheme(opts: {
  theme?: OrigamiTheme;
  mood?: OrigamiMood;
  motion?: OrigamiMotion;
}) {
  const el = document.documentElement;
  if (opts.theme) el.setAttribute('data-theme', opts.theme);
  if (opts.mood) el.setAttribute('data-mood', opts.mood);
  if (opts.motion) el.setAttribute('data-motion', opts.motion);
}

/* ==========================================================================
   SHEET, BUTTON, BADGE, INPUT
   ========================================================================== */
export interface OrigamiSheetProps extends React.HTMLAttributes<HTMLDivElement> {
  elevated?: boolean;
}

export function OrigamiSheet({ elevated = false, className, ...props }: OrigamiSheetProps) {
  return <div className={cx(elevated ? 'ori-sheet-lifted' : 'ori-sheet', className)} {...props} />;
}

export interface OrigamiButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: 'default' | 'primary' | 'ghost';
  size?: 'md' | 'sm';
}

export function OrigamiButton({
  variant = 'default',
  size = 'md',
  className,
  type = 'button',
  ...props
}: OrigamiButtonProps) {
  return (
    <button
      type={type}
      className={cx(
        'ori-btn',
        variant === 'primary' && 'ori-btn-primary',
        variant === 'ghost' && 'ori-btn-ghost',
        size === 'sm' && 'ori-btn-sm',
        className,
      )}
      {...props}
    />
  );
}

export interface OrigamiBadgeProps extends React.HTMLAttributes<HTMLSpanElement> {
  accent?: boolean;
}

export function OrigamiBadge({ accent = false, className, ...props }: OrigamiBadgeProps) {
  return <span className={cx('ori-badge', accent && 'ori-badge-accent', className)} {...props} />;
}

export function OrigamiInput({
  className,
  ...props
}: React.InputHTMLAttributes<HTMLInputElement>) {
  return <input className={cx('ori-input', className)} {...props} />;
}

/* ==========================================================================
   OWNED BASE UI WRAPPERS — ACCORDION (3D Crease Unfold)
   ========================================================================== */
export const OrigamiAccordion = {
  Root: ({ className, ...props }: React.ComponentProps<typeof Accordion.Root>) => (
    <Accordion.Root className={mergeBaseClass('ori-accordion', className)} {...props} />
  ),
  Item: ({ className, ...props }: React.ComponentProps<typeof Accordion.Item>) => (
    <Accordion.Item className={mergeBaseClass('ori-accordion-item', className)} {...props} />
  ),
  Trigger: ({
    className,
    children,
    ...props
  }: React.ComponentProps<typeof Accordion.Trigger>) => (
    <Accordion.Header className="ori-accordion-header">
      <Accordion.Trigger className={mergeBaseClass('ori-accordion-trigger', className)} {...props}>
        <span>{children}</span>
        <ChevronDown size={15} className="ori-accordion-chevron" />
      </Accordion.Trigger>
    </Accordion.Header>
  ),
  Panel: ({
    className,
    children,
    leafStyle,
    ...props
  }: React.ComponentProps<typeof Accordion.Panel> & { leafStyle?: React.CSSProperties }) => (
    <Accordion.Panel className={mergeBaseClass('ori-accordion-panel', className)} {...props}>
      <div className="ori-accordion-fold-leaf" style={leafStyle}>
        {children}
      </div>
    </Accordion.Panel>
  ),
};

/* ==========================================================================
   DIALOG (Envelope Unfold) & SIDE SHEET (Spine-Hinged Book Flap)
   ========================================================================== */
export const OrigamiDialog = {
  Root: Dialog.Root,
  Trigger: Dialog.Trigger,
  Close: Dialog.Close,
  Title: ({ className, ...props }: React.ComponentProps<typeof Dialog.Title>) => (
    <Dialog.Title className={mergeBaseClass('ori-dialog-title', className)} {...props} />
  ),
  Description: ({ className, ...props }: React.ComponentProps<typeof Dialog.Description>) => (
    <Dialog.Description className={mergeBaseClass('ori-dialog-desc', className)} {...props} />
  ),
  Content: ({ className, children, ...props }: React.ComponentProps<typeof Dialog.Popup>) => (
    <Dialog.Portal>
      <Dialog.Backdrop className="ori-dialog-backdrop" />
      <Dialog.Popup className={mergeBaseClass('ori-dialog-popup', className)} {...props}>
        {children}
      </Dialog.Popup>
    </Dialog.Portal>
  ),
  SideContent: ({ className, children, ...props }: React.ComponentProps<typeof Dialog.Popup>) => (
    <Dialog.Portal>
      <Dialog.Backdrop className="ori-dialog-backdrop" />
      <Dialog.Popup className={mergeBaseClass('ori-side-sheet', className)} {...props}>
        <div className="ori-side-spine-shadow" />
        {children}
      </Dialog.Popup>
    </Dialog.Portal>
  ),
  CloseIconButton: () => (
    <Dialog.Close className="ori-btn ori-btn-ghost ori-btn-sm" aria-label="Close">
      <X size={15} />
    </Dialog.Close>
  ),
};

/* ==========================================================================
   POPOVER (Hinged Paper Flap)
   ========================================================================== */
export const OrigamiPopover = {
  Root: Popover.Root,
  Trigger: Popover.Trigger,
  Close: Popover.Close,
  Title: Popover.Title,
  Description: Popover.Description,
  Content: ({
    sideOffset = 8,
    align,
    className,
    children,
  }: {
    sideOffset?: number;
    align?: React.ComponentProps<typeof Popover.Positioner>['align'];
    className?: string;
    children?: React.ComponentProps<typeof Popover.Popup>['children'];
  }) => (
    <Popover.Portal>
      <Popover.Positioner sideOffset={sideOffset} align={align} className="ori-popup-positioner">
        <Popover.Popup className={cx('ori-flap-popup ori-popover-popup', className)}>
          {children}
        </Popover.Popup>
      </Popover.Positioner>
    </Popover.Portal>
  ),
};

/* ==========================================================================
   TABS (Segmented Pill Indicator + Sheet Turn)
   ========================================================================== */
export const OrigamiTabs = {
  Root: Tabs.Root,
  List: ({ className, children, ...props }: React.ComponentProps<typeof Tabs.List>) => (
    <Tabs.List className={mergeBaseClass('ori-tabs-list', className)} {...props}>
      {children}
      <Tabs.Indicator className="ori-tabs-indicator" />
    </Tabs.List>
  ),
  Tab: ({ className, ...props }: React.ComponentProps<typeof Tabs.Tab>) => (
    <Tabs.Tab className={mergeBaseClass('ori-tab', className)} {...props} />
  ),
  Panel: ({ className, ...props }: React.ComponentProps<typeof Tabs.Panel>) => (
    <Tabs.Panel className={mergeBaseClass('ori-tabs-panel', className)} {...props} />
  ),
};

/* ==========================================================================
   MENU (Hinged Flap Command Menu)
   ========================================================================== */
export const OrigamiMenu = {
  Root: Menu.Root,
  Trigger: Menu.Trigger,
  Separator: ({ className, ...props }: React.ComponentProps<typeof Menu.Separator>) => (
    <Menu.Separator className={mergeBaseClass('ori-menu-sep', className)} {...props} />
  ),
  Item: ({ className, ...props }: React.ComponentProps<typeof Menu.Item>) => (
    <Menu.Item className={mergeBaseClass('ori-menu-item', className)} {...props} />
  ),
  Content: ({
    sideOffset = 6,
    align,
    className,
    children,
  }: {
    sideOffset?: number;
    align?: React.ComponentProps<typeof Menu.Positioner>['align'];
    className?: string;
    children?: React.ComponentProps<typeof Menu.Popup>['children'];
  }) => (
    <Menu.Portal>
      <Menu.Positioner sideOffset={sideOffset} align={align} className="ori-popup-positioner">
        <Menu.Popup className={cx('ori-flap-popup ori-menu-popup', className)}>
          {children}
        </Menu.Popup>
      </Menu.Positioner>
    </Menu.Portal>
  ),
};

/* ==========================================================================
   SELECT (Cardstock Select)
   ========================================================================== */
export const OrigamiSelect = {
  Root: Select.Root,
  Trigger: ({ className, children, ...props }: React.ComponentProps<typeof Select.Trigger>) => (
    <Select.Trigger className={mergeBaseClass('ori-select-trigger', className)} {...props}>
      {children}
      <Select.Icon>
        <ChevronDown size={14} className="muted" />
      </Select.Icon>
    </Select.Trigger>
  ),
  Value: Select.Value,
  Content: ({
    sideOffset = 6,
    className,
    children,
  }: {
    sideOffset?: number;
    className?: string;
    children?: React.ComponentProps<typeof Select.Popup>['children'];
  }) => (
    <Select.Portal>
      <Select.Positioner sideOffset={sideOffset} className="ori-popup-positioner">
        <Select.Popup className={cx('ori-flap-popup ori-select-popup', className)}>
          {children}
        </Select.Popup>
      </Select.Positioner>
    </Select.Portal>
  ),
  Item: ({ className, children, ...props }: React.ComponentProps<typeof Select.Item>) => (
    <Select.Item className={mergeBaseClass('ori-select-item', className)} {...props}>
      <Select.ItemText>{children}</Select.ItemText>
      <Select.ItemIndicator>
        <Check size={14} />
      </Select.ItemIndicator>
    </Select.Item>
  ),
};

/* ==========================================================================
   SWITCH, SLIDER, CHECKBOX, TOOLTIP, COLLAPSIBLE
   ========================================================================== */
export function OrigamiSwitch({
  className,
  ...props
}: React.ComponentProps<typeof Switch.Root>) {
  return (
    <Switch.Root className={mergeBaseClass('ori-switch', className)} {...props}>
      <Switch.Thumb className="ori-switch-thumb" />
    </Switch.Root>
  );
}

export function OrigamiSlider({
  label,
  valueLabel,
  ariaLabel,
  className,
  ...props
}: React.ComponentProps<typeof Slider.Root> & {
  label?: React.ReactNode;
  valueLabel?: React.ReactNode;
  ariaLabel?: string;
}) {
  return (
    <Slider.Root className={mergeBaseClass('ori-slider-root', className)} {...props}>
      {(Boolean(label) || Boolean(valueLabel)) && (
        <div className="between" style={{ fontSize: 12.5 }}>
          <span style={{ fontWeight: 500 }}>{label}</span>
          <span className="mono muted">{valueLabel}</span>
        </div>
      )}
      <Slider.Control className="ori-slider-control">
        <Slider.Track className="ori-slider-track">
          <Slider.Indicator className="ori-slider-indicator" />
          <Slider.Thumb className="ori-slider-thumb" aria-label={ariaLabel} />
        </Slider.Track>
      </Slider.Control>
    </Slider.Root>
  );
}

export function OrigamiCheckbox({
  className,
  ...props
}: React.ComponentProps<typeof Checkbox.Root>) {
  return (
    <Checkbox.Root className={mergeBaseClass('ori-checkbox', className)} {...props}>
      <Checkbox.Indicator>
        <Check size={12} strokeWidth={2.8} />
      </Checkbox.Indicator>
    </Checkbox.Root>
  );
}

export const OrigamiTooltip = {
  Provider: Tooltip.Provider,
  Root: Tooltip.Root,
  Trigger: Tooltip.Trigger,
  Content: ({
    sideOffset = 8,
    children,
  }: {
    sideOffset?: number;
    children?: React.ComponentProps<typeof Tooltip.Popup>['children'];
  }) => (
    <Tooltip.Portal>
      <Tooltip.Positioner sideOffset={sideOffset} className="ori-popup-positioner">
        <Tooltip.Popup className="ori-tooltip-popup">{children}</Tooltip.Popup>
      </Tooltip.Positioner>
    </Tooltip.Portal>
  ),
};

export const OrigamiCollapsible = Collapsible;
