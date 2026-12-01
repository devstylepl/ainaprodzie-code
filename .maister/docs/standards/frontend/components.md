## Components

Looks and states: [DESIGN.md › Components](../../../../DESIGN.md#components); these rules cover how components are built.

### Single Responsibility
Each component does one thing.

### Reuse Before Building
Before building a control or surface, look for its primitive in `components/ui` ([design-system.md](design-system.md)); extend it with a prop when a current caller needs a variant.

### One Owner per Ticket Fact
A ticket fact shown in more than one place (status, priority, the response clock with its SLA state, waiting time) is rendered by the one owning component or formatter, such as the ticket list's Response cell, so two views never show different figures or words. A new place imports that owner instead of formatting the fact again, adding a prop if the layout differs. A place shaped like another view (a short list styled as the list's rows) shows that view's facts; any other fact carries a visible label.

### Composability
Combine smaller components.

### Clear Interface
Typed props with sensible defaults; a prop's name says what it does, and a doc comment covers only what name and type cannot (why a variant exists).

### Encapsulation
Expose only what callers need.

### Consistent Naming
Names state purpose.

### Local State
State lives where used; lift only when needed.

### Minimal Props
Many props: split or compose.
