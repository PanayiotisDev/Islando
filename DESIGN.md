# Design of Islando

Quiet and well made: near-black or ivory, one deep colour, generous space. Tokens and components are in `ui/family`, the font is Commissioner.

- **Main job:** put an island around the camera and fit it to the phone.
- **Colour:** steel leads. Sand is for the main button only. Colour appears in the pattern, the main button and small icons, nowhere else.
- **Pattern:** waves. Capsules spread from the real island at the camera and follow its size. The stage stays at the top while the page scrolls, so the island is always visible. Each wave is a little flatter than the one inside it; the last is halfway between a capsule and 72 dp corners. No second, drawn island: before the window is allowed, the first screens draw the same island in the same place, with the same code.
- **Home:** stage, state as the headline with the main switch, animation selector, then tiles for styles, position, apps, access, how it works and about. Position and access open in place.
- **Styles:** "Match this app", and the colour of the island: nine quiet colours, sliders for hue, strength and brightness, and a way back to white and black. The real island is the preview.
- **Lists of apps:** the same stage, lower, so that the list gets the room.
- **About:** the same tiles as home. Privacy, common problems, the problem report and the licences open in place; support and source code have an arrow that points out, because they open the browser.
- **First screens and "How it works":** the island plays a sample song and the user tries five gestures on it, one per screen. Nothing has to be allowed for that. A × beside five progress bars skips or closes it. A card fills the rest with an example from daily life and a drawing.
- **When a gesture worked:** the result stays for 0.8 s, then the island itself draws a circle and a tick, and light runs from it through the waves. Only in the guide; in daily use the island never shows this.
- **Promise:** "Music, calls and timers around your camera". The same words on the first screen and in the README.
- **Main button:** one per screen, only while a needed permission is missing and at the start and end of the first screens.
- **Opening and closing:** a page grows out of its tile and goes back into it. Page, waves, tiles and island start in the same frame and share one spring without overshoot (`FamilyMotion.flow`), which keeps its speed when turned back halfway.
- **Pressing:** tiles shrink to 0.985, bare icons and words to 0.92, the main button sinks and shrinks to 0.98. No ripple.
- **Themes:** dark and light, following the phone. Everything has to work at 200 % text size and on a narrow phone.

## The floating island

- Black in dark mode, white in light mode, or the colour the user chose. `IslandLook.of` picks the text colour that reads better on it and shifts green, red and orange until they can be seen. Every island but the black one has a thin edge. The idle dot is always black.
- Two looks, both in `ui/theme/IslandLook.kt`: the plain one, and the one of the app with "Match this app". Sizes, places, gestures and motion are the same in both. An icon that the island uses needs both an `ic_ui_` and an `ic_line_` file.
- Small events stay at the height of the pill. The music pill has no text.

## Icon

An "i" under the black island, on steel; the camera in the island is its dot.
