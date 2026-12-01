## Accessibility

Accessible names, live regions and focus moves per component: [DESIGN.md › Components](../../../../DESIGN.md#components); these are the rules behind them.

### Semantic HTML
Use the elements that carry meaning (nav, main, button).

### Keyboard Navigation
Every interactive element is keyboard-operable with a 2px `accent.focusRing` ring on `:focus-visible`, in any palette.

### Color Contrast
Text meets 4.5:1, control edges and states 3:1 (WCAG 2.2 AA; `border.control` meets it); measured ratios in [DESIGN.md › Colors](../../../../DESIGN.md#colors). Pair every colour signal with words.

### Alt Text and Labels
Images get alt text, inputs labels.

### Screen Reader Checks
Tests query by role and accessible name; a new view's names, landmarks and live regions are read in a real browser's accessibility snapshot.

### ARIA When Needed
ARIA where semantic HTML falls short.

### Heading Structure
Heading levels follow document order.

### Focus Management
Focus moves deliberately in dynamic content, modals and route changes.
