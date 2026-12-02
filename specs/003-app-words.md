# Spec 003: app words on the remote layout

> Owner: Santi · Status: approved · Date: 2026-12-01

## 0. Owner summary
- Same remote-style layout as v0.1.19, with your words: Memoria, Luz, Gravedad cero, Plana, Antirronquido,
  Subir/Bajar under each bed icon, and Temporizador, Cabeza, Pies, Encender/apagar, Modo for the massage.
- No capitals anywhere except PARAR. Everything still fits on one screen on the A06 and the Pixel.
- Taste items for you: all wording (`COPY.md`), the flashlight icon next to "Luz", "¿?" when the massage state is unknown.
- Bug found on the way: "Temporizador" broke mid-word on the A06; fixed, and a test now blocks any word split.
- No assumptions added; massage status and logging are unchanged from v0.1.19.

## 1. Problem and user
- **Who / job**: the owner prefers the app's own words over the remote's labels (taste, owner decides).

## 2. Scope
- **In**: key labels and section titles (strings.xml + COPY.md), icons kept beside words, sizes so text fits.
- **Out**: BedNotify logging, status polling, massage logic (hub is capturing with v0.1.19), layout order.

## 3. Risk lane
- [x] **Fast lane**: copy and layout only.

## 4. Acceptance criteria
No new criteria: words are preferences (not tested). AC-15 (one screen at 360×728 and 411×840 dp) and AC-16
(remote order) from spec 002 still apply. Regression check added: no on-screen word breaks across lines
(`WordWrapTest`).

## 7a. Assumptions
None.

## 8. Owner test
1. Open the app on the A06: every label is readable, nothing scrolls, no word is split.
2. **Decide**: wording in `COPY.md`.
