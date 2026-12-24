---
name: Mobile Tester
description: A test scenario read as a railway timetable.
colors:
  signal: "#ffd21f"
  signal-hover: "#ffe270"
  on-signal: "#12151c"
  bg: "#eef1f5"
  surface: "#ffffff"
  ink: "#12151c"
  muted: "#4a5160"
  rule: "#d3d9e2"
  control: "#747d8e"
  link: "#1446b8"
  ok: "#12653a"
  ok-soft: "#dcf1e4"
  bad: "#b01c2e"
  bad-soft: "#fce4e6"
  warn: "#7a4b00"
  warn-soft: "#fff0c7"
  board: "#12151c"
  dark-bg: "#0d1533"
  dark-surface: "#152047"
  dark-ink: "#f3f5fc"
  dark-muted: "#b4bedb"
  dark-control: "#7f8cb8"
  dark-link: "#a3c0ff"
  dark-ok: "#7fe0a8"
  dark-bad: "#ffa6ad"
  dark-warn: "#ffd880"
  dark-board: "#060a1c"
typography:
  headline:
    fontFamily: "Atkinson Hyperlegible Next Variable, Helvetica Neue, Arial, sans-serif"
    fontSize: "1.75rem"
    fontWeight: 700
    lineHeight: 1.2
    letterSpacing: "-0.01em"
  title:
    fontSize: "1.25rem"
    fontWeight: 700
    lineHeight: 1.2
  body:
    fontSize: "1rem"
    fontWeight: 400
    lineHeight: 1.5
  code:
    fontFamily: "Atkinson Hyperlegible Mono Variable, ui-monospace, Menlo, monospace"
rounded:
  md: "4px"
components:
  button:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.ink}"
    rounded: "{rounded.md}"
    padding: "0.5rem 1rem"
    height: "2.75rem"
  button-primary:
    backgroundColor: "{colors.ink}"
    textColor: "{colors.surface}"
  button-signal:
    backgroundColor: "{colors.signal}"
    textColor: "{colors.on-signal}"
---

# Design System: Mobile Tester

## Overview

**Creative North Star: "The Timetable"**

A scenario is a line with numbered stops, and each verdict arrives at the stop it belongs to. The look comes from Swiss railway print and signage: poster yellow, ink and white in the light theme, station-sign blue with the same yellow in the dark one. The rail reference stays in the form. Labels always use the product's own words: goal, step, report.

The values above are defined in [web/src/index.css](web/src/index.css), which is the source of truth.

## Colors

- **Signal yellow** marks where you are and what to do next: the masthead, the current page, the open scenario, and Run. Text on it is always ink.
- **Ink and white** draw the line, the rules and the ordinary primary button. In the dark theme the primary button turns yellow.
- **Blue** is for links, focus and native control accents.
- **Green, red and amber** report results only.

**The Two Signals Rule.** Color never carries a result alone. A pass has a check, a word and a round marker; a failure has a cross, a word and a square one.

**The Contrast Rule.** Text meets 4.5:1 and control borders meet 3:1 on every surface they appear on, in both themes. Check a new pair before adding it.

## Typography

One family does everything: Atkinson Hyperlegible Next, drawn by the Braille Institute to keep similar characters apart. That matters when reading identifiers. Its mono companion is only for code, package names and tool output. Sizes are fixed in rem; hierarchy comes from weight and a tight scale.

## Layout

- Content is at most 80rem wide. Scenarios use an 18rem index beside the open scenario, and collapse to one column under 60rem.
- Settings put section names in a left column and fields on the right.
- The run board pins to the bottom of the open scenario. It stops pinning on narrow or short windows, where it would cover the work.
- Everything works at 320px wide without horizontal scrolling.

## Elevation & Depth

Flat. Depth is a change of surface, never a shadow. Panels are not nested.

## Shapes

A 4px radius on controls and panels. Lines are heavy: 6px for the scenario line, 4px for section rules. Circles belong to stops.

## Components

- **The line:** an ordered list with a marker per stop. While a run is active, yellow travels along it continuously. The agent does not report which step it is on, so the motion never settles at a stop.
- **Departure board:** the dark strip with app, backend, elapsed time, result and Run. It is dark in both themes, with a white focus ring.
- **Buttons:** at least 44px tall. Icon buttons are 40px and always named. Unavailable buttons use `aria-disabled`, so they keep focus.
- **Fields:** visible label, help below, error above the help with an icon. Fields grow with their text.
- **Focus:** a 3px solid ring with a 2px offset.

## Do's and Don'ts

- Do put a problem next to the control that fixes it.
- Do keep messages on screen until something changes. Nothing important disappears on a timer.
- Do route motion through CSS so the global reduced-motion rule can stop it.
- Don't call a run passed because the agent finished. Only step verdicts can say that.
- Don't use yellow for text or thin marks on light surfaces.
- Don't use rail vocabulary in the interface.
