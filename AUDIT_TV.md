# SharedPhotos TV fork — source audit

## Scope

Reviewed the supplied `SharedPhotos-master.zip` source tree. This is a source-level audit; the project has not yet been built or tested on a physical Android TV.

## What is already implemented

- The app already has a Leanback theme and a `layout-television` resource variant.
- DLNA discovery and browsing are implemented through Cling (`filesystem/dlna`).
- The filesystem model distinguishes devices, containers (folders), and image items.
- `SharedPhotosActivity` displays the current directory in a `GridView`.
- `SlideshowActivity` browses only image items from the selected directory (`PathLoader(..., true)` filters out containers), so next/previous is already scoped to the current folder.
- `ImageAdapter` loads thumbnails asynchronously; album thumbnails can be derived from images in the folder.
- The app already stores GridView view state per path while navigating between folders.

## Confirmed navigation/UI issues

1. **GridView is detached and reattached on every directory load.** In `SharedPhotosActivity.onLoadFinished()`, `setAdapter(null)` followed by `setAdapter(adapter_)` is explicitly used to force scrolling to the top. On Android TV this also disrupts the selected row/focus state used by D-pad navigation.
2. **The TV grid has no explicit focus/selection treatment.** `layout-television/activity_sharedphotos.xml` does not define a dedicated list selector, so the currently focused item can be difficult to identify.
3. **Per-directory view state is only kept in memory.** `state_` was not included in `onSaveInstanceState()`, so rotation/process recreation could lose saved scroll/selection state.
4. **The photo resource fallback contains a URL selection bug.** In `filesystem/dlna/ListTask.java`, the code finds a supported JPEG `Res`, but assigns `item.getFirstResource().getValue()` instead of the selected resource's `res.getValue()`. Servers that list a non-JPEG resource first can therefore yield the wrong URL.
5. **Folder and image items are intentionally separate in the list.** `ListTask` appends containers first and images second. This naturally gives a folders-first view, but it does not globally sort folders and photos together.

## First small fixes applied in this working copy

- Kept the `GridView` adapter attached while refreshing directory contents.
- Restored the saved `GridView` state for each directory and persisted the state map through Activity recreation.
- Explicitly selected the first item when entering a directory for which no prior view state exists, then returned focus to the grid.
- Added a visible TV grid selector for focused/pressed/selected items to both TV and phone layouts.
- Corrected the JPEG fallback to use the resource that was actually selected.

These are deliberately conservative changes. They preserve the existing Java/Cling DLNA implementation and do not yet replace the UI architecture.

## Important design point: folder mode vs flat mode

The current `PathLoader(ignoreCollections=true)` only filters folder entries from one directory listing. It does **not** recursively walk child folders. Therefore it is not sufficient to implement a true “all photos from all folders” flat gallery. A real flat mode needs a recursive indexer with cancellation, progress reporting, duplicate handling, and bounded memory/cache use. The initial TV design should keep folders enabled by default; flat mode should be added only as a separate, explicit feature.

## Phase 1 — reliable TV navigation: current implementation

- Kept the `GridView` adapter attached while refreshing directory contents and added a visible TV selector.
- Persisted per-directory GridView state through Activity recreation.
- Added a breadcrumb line (`Devices › server › folder`) and an explicit Up button. The button is hidden at the devices root; D-pad Up from the grid can move focus to it.
- Added explicit re-selection of the just-opened image when returning from `SlideshowActivity`.
- Kept the original DLNA and slideshow implementation unchanged.

Still to verify on a physical Android TV: focus transitions with different remotes, restoration after long-running slideshow, and behavior with empty/large directories or a disconnected DLNA server.

## Recommended implementation sequence

### Remaining Phase 1 work
- Ensure left/right in the photo viewer stays within the current directory.
- Test empty folders, slow DLNA servers, disconnects, and large directories.

### Phase 2 — simple gallery UI
- Replace the old `GridView` with `RecyclerView` + `GridLayoutManager` (or keep GridView if the TV device proves it performs better).
- Use a card-style thumbnail tile with folder/photo distinction and clear focus scaling/ring.
- Provide configurable thumbnail density and sorting (name / EXIF capture date).
- Keep folders visible by default; add an optional recursive flat view as a later feature.

### Phase 3 — maintenance
- Modernize Gradle/Android Gradle Plugin and replace retired JCenter dependency resolution.
- Review Cling/Jetty compatibility with current Android versions and cleartext networking.
- Add automated tests for path equality, item selection, sorting, and recursive indexing.
- Build and test on the actual Haier Android TV before changing target SDK or dependency versions aggressively.

## Build status

Not built in this environment. XML resources parse successfully. An attempted Gradle build could not start because the wrapper needs to download Gradle 6.1.1 from `services.gradle.org`, which is unreachable in this environment. The repository uses Android Gradle Plugin `4.0.1`, `compileSdkVersion 30`, and old dependencies; a current Android Studio/SDK build should be attempted after the first functional UI pass, with dependency and Gradle modernization handled as a separate change to keep failures diagnosable.


## TV visual pass and app branding

- Replaced the launcher icon with a custom photo-gallery / network-sharing mark; added density-specific mipmap assets.
- Updated the Android TV banner to match the new icon.
- Redesigned grid cells as dark cards with larger landscape previews, readable two-line labels, and a folder badge.
- Added a cyan focus outline and amber pressed state for remote-control navigation.
- Kept the existing DLNA thumbnail loading behavior; folder cards can still use their first-photo preview, with a folder marker overlaid.
- Increased the default grid column width to 210dp and preview height to 145dp.

## Follow-up fix: DLNA device activation and launcher artwork

- The grid card root was focusable but explicitly non-clickable. It is now clickable as well, so D-pad center/Enter activation can be dispatched consistently by GridView.
- Replaced all `mipmap/ic_launcher.png` density variants (the manifest's actual `android:icon` source), as well as legacy drawable launcher variants.
- Replaced `drawable-nodpi/ic_banner.png`, which is the separate Android TV Leanback launcher artwork referenced by `android:banner`.
- This fixes resource wiring and the card's activation configuration; runtime verification on the target TV is still required.
