## Responsive Design

The layouts are in [DESIGN.md › Layout](../../../../DESIGN.md#layout); these are the rules they follow.

### Mobile-First
Write responsive values mobile-first, as Chakra's responsive props read them: the `base` value is the phone's, wider widths override it.

### Breakpoints for the Shell, Container Queries for Components
Chakra's breakpoints (`sm`, `md`, `lg`) decide only what depends on the window: the app shell's header, and whether the chat docks beside the page or covers it. A component whose layout depends on the room it has (the ticket table, the ticket page's columns, a segmented toggle's row) switches on a container query of its own width, because the docked chat narrows it without changing the window. Never replace such a container query with a breakpoint: at 1024px with the chat open, a breakpoint would pick the wide layout for a narrow column. Media queries on other features (`pointer: coarse`, `prefers-reduced-motion`) are fine.

### Fixed Geometry Where State Varies
Layouts are fluid between their switch points (flexible rows, wrapping clusters, columns that take the rest), but widths that keep things from moving are fixed in pixels on purpose: state-dependent table columns, the chat panel, the facts column, the login card, reserved slots for changing text ([css.md](css.md)). Sizes are written in `px`, the unit DESIGN.md and the code use; there is no rem scale.

### Cross-Device Testing
Check a layout at phone width (320 and 375px), at each container switch point and at desktop widths, with the chat both open and closed.

### Touch-Friendly
On a coarse pointer every button, input, select, combobox and option is at least 44px tall (buttons also 44px wide) with 16px control text (the Touch Floor Rule in [DESIGN.md › Layout](../../../../DESIGN.md#layout)). `globalCss` in `theme.ts` sets the floor once; a control whose own `min-height` or `min-width` outranks it restates it with `TOUCH_FLOOR` from `components/ui/control-style.ts`. Test for the pointer, not the width: a touch laptop is wide.

### Readable Typography
Body text stays at 15px at every width; nothing is set below the chip's 11px ([DESIGN.md › Typography](../../../../DESIGN.md#typography)).

### Content Priority
Source order is the reading order on a phone and for the keyboard; a wider layout places blocks beside each other without reordering the DOM.
