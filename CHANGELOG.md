# Changelog

## v1.1.29

- Added POCO Launcher (`com.mi.android.globallauncher`) support across Xposed scope, launcher hooks, SystemUI/caption broadcasts, and the Device Compatibility checker (fixes POCO Pad / POCO Pad X1 detection).
- Improved the Device Compatibility checker to show the detected launcher package/version and default Home package in the compatibility report.

## v1.1.28

- Added per-app unread notification badges on taskbar dock icons and left/right swipe-to-clear in the Notifications popup.
- Added a macOS-style Now Playing taskbar pill and floating media popover with album art, live scrubbable progress bar, and playback controls.
- Added live desktop theming (Dark, Light, and System Auto modes, accent color swatches, surface tint presets, and taskbar corner radius) plus a Light/Dark toggle in the companion app.
- Added per-app window launch rules (Default, Maximized, Freeform, and Saved Window Size) accessible from taskbar icon long-press menus and the companion app.
- Added a Device Compatibility checker screen and long-press removal for Classic DeX desktop shortcuts.

## v1.1.27

- Fixed tapping newly added Classic DeX shortcuts so they open their apps correctly.
- Preserved the compact Classic DeX desktop scale while adding widgets and leaving edit mode.
- Kept newly added shortcut positions in the Classic DeX-only layout.

## v1.1.26

- Kept the Classic DeX taskbar at the bottom when opening App Grid or Search.
- Redesigned Control Center with compact quick controls, labeled sliders, and a bottom action row.
- Aligned Control Center icons, labels, and status text across tiles.
- Added extra rows for Classic DeX app shortcuts and saved their positions separately from the normal home screen.
- Softened the taskbar surface with rounded upper corners and a muted green tint.

## v1.1.25

- Centered and vertically aligned the app icons, and moved App Grid and Search to the left of the navigation controls.
- Added a compact desktop shortcut grid for Classic DeX and kept the icons compact while dragging.
- Enabled the drawer closing animation on app launch and restored the taskbar position when the drawer closes.
- Separated pinned and running-only apps on the Classic DeX taskbar and made focused, visible, and minimized indicators easier to distinguish.
- Added a Home screen shortcut action in the companion app.
- Added a check for newer stable GitHub releases with release notes and a download-page link.

## v1.1.24

- Redesigned the companion app with a two-column tablet layout and a stacked layout for narrower windows.
- Grouped desktop controls and taskbar sizing, with live values alongside each slider.
- Fixed the Classic DeX app grid being clipped to taskbar height. App search opens with the input field focused.
- Restored the native dock when switching back to Workstation and the configured taskbar height when returning to Classic DeX.
- Widened the minimize target and adjusted the handoff between the squeeze animation and Xiaomi’s window transition.

## v1.1.23

- Updated the minimize animation and its timing.

[Release and downloads](https://github.com/ctrl-spidey/HyperDeX/releases/tag/v1.1.23)
