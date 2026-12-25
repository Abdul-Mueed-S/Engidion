# Engidion

An offline organiser for engineering students: notes and files by subject, timetable, attendance,
tasks, marks, study timer, calculators, and an optional home screen (launcher).

## Build
Open in Android Studio and run `assembleDebug`. Minimum Android 7.0 (API 24).
Install over an existing copy with `adb install -r app-debug.apk` to keep its data.

## Commands
Type in a search bar (home, subject, Search or the app drawer) and press **Go**.

| Command | Opens |
|---|---|
| `/today` `/tasks` `/timetable` `/calendar` | those screens |
| `/attendance` `/marks` `/assignments` `/termwork` | those screens |
| `/study` `/weekly` `/collections` `/trash` | those screens |
| `/apps` `/calculator` `/rules` `/screentime` `/home` | those screens |
| `/search_everything` | search across all semesters |
| `/settings` `/settings/appearance` `/settings/themes` | settings |
| `/settings/backup` `/settings/transfer` | backup, export and import |
| `/sem_1` to `/sem_8` | switches semester |
| `/subject_name` | that subject, spaces written as `_` |
| `/exam_name` `/notes_name` `/marks_name` | that subject's exam mode, scratchpad, marks |
| `/scientific` `/tools` `/multimeter` `/tool_name` | calculators and tools |
| `/timer` | the running study timer |

`/` alone, or part of a name, lists the matches. Other text fields cannot start with `/`.

## How features connect
- **Now card (launcher):** the current class with scan, last file and tasks; free gaps; pinned and IMP files; one suggestion.
- **Suggestions (Today):** weak marks without study, low attendance, exams within 7 days, screen time before a test.
- **Attachments:** hold or open a task, mark or class, then *Files*. Task reminders get an *Open files* button.
- **Send to…:** from a file to a task, the scratchpad or the home screen.
- **Tags:** tag files, then make a collection with `#tag`.
- **Page blocks:** on a subject, choose what shows on top; tap in the order you want.
- **My rules (Settings):** when a class or study session starts or ends, or an exam is near, do an action.
  In the background Android only allows a notification, which you tap.
- **Scans and notes** captured during a class are filed under that subject.

## Also
- PDF attachments with a page number open at that page inside Engidion.
- Arrange panels, widgets, favourites and page blocks by dragging.
- Swipe a favourite right to add one of that app's widgets to its pop-up.
- Tap a suggestion to act on it, or to hide it for a day or a week.

## Launcher
Alphabet bar, list of favourites (swipe right for a pop-up), widget stack, notification and media previews.

## Permissions (all optional)
| Access | Used for |
|---|---|
| Accessibility | double-tap lock, leaving Shorts and Reels |
| Notification access | previews and media controls |
| Usage access | screen time |

Apps shared as an APK with these may be blocked by Play Protect.

## Data
Everything stays on the phone; use **Backup and restore** for copies.
Android's cloud backup leaves out saved files.

## Known limits
- Shorts and Reels detection depends on those apps' screen names and can stop working after an update.
- Attachments follow a task, class or mark by name and time, so rename it after a restore, not between backup and restore.