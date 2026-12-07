# Redesign 1.0.0 (Material 3 Expressive)

How the interface of Questwave 1.0.0 is built, for whoever continues the work.

## Theme

* Base theme: `Theme.Material3Expressive.DayNight` (`Base.Theme.QP.Translucent` and `Theme.QP.*` in `values/styles.xml`).
  The palette is in `values/colors_theme.xml` and `values-night/colors_theme.xml`
  (blue, brand colour `#1D45B8`). Dynamic colours (Android 12+) are applied by `ThemeUtil`
  when the option is on; the choice of light, dark or system is `ThemeUtil.KEY_THEME`.
* Screens use theme attributes (`colorSurfaceContainer`, `colorSecondaryContainer`,
  `colorPrimaryContainer`, ...), not fixed colours, so they follow every mode.
* **The game screen and dialogs are deliberately not themed**: games set their own colours
  and backgrounds (day, evening, night). `web_*`, `title_*` and the grey separator in
  `fragment_game_main.xml` stay as they are.

## Top bar

`view_top_bar.xml` + `helpers/utils/TopBar.java`. Some devices ignore the toolbar content
insets, so `TopBar.align()` measures the laid-out buttons and title and corrects them with
translations (button circle 40 dp, side margin 16 dp, title gap 16 dp, title centred on the
button centre). Do not give the `<include>` of the toolbar an `android:id`.

## Library (`activity_stock.xml`, `StockActivity`)

* Declare the fragment host **first** in the ConstraintLayout: a match_parent host declared
  after non-elevated views takes their touches (the menu buttons stop working).
* The "+" menu: `isHideFABMenu` in `StockViewModel` (true at start), `fabScrim`, `copyFAB`
  ("Add game"), `createFAB` ("Choose games folder"); `StockActivity.updateFabLook()` animates
  the corner radius and the "+" / "✕" icon; "back" closes an open menu first.

## Settings (`res/xml/settings.xml`, `ui/settings`)

* Nested `PreferenceScreen`s opened through `OnPreferenceStartScreenCallback`.
* `SettingsFragment.setUpSegmentedList()` draws the rows as rounded segments (big outer, small
  inner corners) and puts icons into tonal tiles; it works on the attached rows because
  `PreferenceGroupAdapter` is restricted API (lint fails on it).
* Custom preferences in `ui/settings/pref`: `PillListPreference`, `PillEditTextPreference`
  (value pill in `widgetLayout`), `AboutHeroPreference` (the card on the About screen).
* Dependencies use `android:dependency` with `app:disableDependentsState`.
* Category titles use `@layout/preference_category_qp`.

## Icon

Adaptive 108 dp icon (`ic_launcher_foreground`, background `#1D45B8`), content inside the
66 dp safe zone, `<monochrome>` layer `ic_launcher_monochrome` with even-odd holes.
