## CSS

The values are in [DESIGN.md](../../../../DESIGN.md); its Nothing Moves and One Row Height rules under [Layout](../../../../DESIGN.md#layout) point back here.

### Styling Through Chakra
All styling goes through Chakra UI v3: style props, recipes, `css` objects and `globalCss` in `theme.ts` ([design-system.md](design-system.md)). When a recipe's spacing gets in the way, reset that one property on the call site (see the combobox below).

### Controls Sharing a Form Row Share One Geometry
Every desktop form control in a row (inputs, native selects, comboboxes, custom inputs) has one height; a segmented toggle or button group there matches it and the fields' corner radius. On a coarse pointer the row takes the touch floor from [responsive.md](responsive.md) and still keeps one height.
Every control in a row has the same label row (a `FieldLabel` with the same gap) and nothing else above it. Reset spacing a library wrapper adds: Chakra's `Combobox.Root` recipe sets `gap: 1.5`, so a combobox in a form row passes `gap="0"`. A hidden label adds no margin: `FormField` drops its label-row `mb` when `labelHidden`, and a group caption stands for the hidden labels.
Check alignment in a real browser by comparing bounding-box top and height (jsdom does no layout).

### No Context Shifts: A Change of State Never Moves Untouched Controls
A change of state (scope, filter, empty or loading period, enabled vs disabled) never moves a control the reader did not touch; users find these shifts, tests do not.
Every state of one control draws the same geometry: a disabled or loading variant keeps the enabled one's content and width (a menu button keeps its face, caret included).
A cluster whose content changes width with state reserves a fixed-width slot for the changing part (a pager, a date range or nothing; date inputs have a fixed width), so where it wraps never depends on state.
Group by edge: filters hold the leading edge with `me="auto"`, page actions the trailing edge, so a width change on one side never moves the other.
A header cluster whose width varies by state takes its own row under the title at every width.
What the reader unfolds grows downward from the control they touched: picking Resolved unfolds the resolution field under Status, Link a ticket unfolds its form in its own place, Filters unfolds the grid under the bar. Content below that point may move down; nothing beside or above it moves. Don't reserve empty space for a part that unfolds only on the reader's action.
A page whose one card stands alone on the viewport (the login screen) hangs the card from a fixed top offset instead of centring it vertically: a validation error adds a line under its field, and a centred card would then move everything above the error.
Verify in a real browser by comparing the controls' bounding boxes across every state (each scope, enabled and disabled, empty and full, the chat open and closed) at several widths (375, 1024, 1280, 1300, 1440, 1920) and in both locales: each width must yield exactly one layout. jsdom does no layout and cannot catch this.

### Fixed Table Layout for State-Dependent Cells
A data table whose cells vary by state (status chips, an optional action) uses `table-layout: fixed` with explicit widths for those columns, so a chip added or removed moves no column; verify by comparing bounding boxes across rows in every state. Widths:  [DESIGN.md › Ticket Table](../../../../DESIGN.md#ticket-table-signature).
