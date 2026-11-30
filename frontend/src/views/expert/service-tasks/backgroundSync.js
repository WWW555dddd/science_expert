import { toRaw } from 'vue'

// Element Plus dialogs and message boxes can be teleported outside the work order.
export function pauseBackgroundSync() {
  if (document.hidden) return true
  if (document.activeElement?.matches('input, textarea, select, [contenteditable="true"], [role="combobox"]')) return true
  return Array.from(document.querySelectorAll('[aria-modal="true"], dialog[open]'))
    .some(dialog => dialog.getClientRects().length > 0)
}

// API responses contain plain JSON. Keep the existing Vue object on an unchanged poll.
export function sameSnapshot(current, next) {
  return JSON.stringify(toRaw(current)) === JSON.stringify(next)
}
