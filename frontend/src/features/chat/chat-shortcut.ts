// On a Mac, Ctrl+K deletes to the end of the line in a text field, so the chat takes ⌘K there.
const MAC = /Mac|iPhone|iPad/.test(navigator.platform)

/** The key that opens the chat, as `aria-keyshortcuts` names it and as the toggle shows it. */
export const CHAT_SHORTCUT = MAC
  ? { keys: 'Meta+K', label: '⌘K' }
  : { keys: 'Control+K', label: 'Ctrl K' }

/** The question box, which the shortcut focuses and a proposed action card takes the focus from. */
export const CHAT_INPUT_ID = 'chat-question'

/** Ctrl+K (⌘K on a Mac) with no other modifier, also while the user types in a field. */
export function isChatShortcut(event: KeyboardEvent): boolean {
  return (
    event.key.toLowerCase() === 'k' &&
    (MAC ? event.metaKey && !event.ctrlKey : event.ctrlKey && !event.metaKey) &&
    !event.altKey &&
    !event.shiftKey &&
    !event.isComposing
  )
}
