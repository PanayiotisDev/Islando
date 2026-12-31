# How Islando works

Kotlin and Jetpack Compose, one module, package `dev.islando.app`, Android 14 (API 34) and newer.

| Part | What it holds |
|---|---|
| `core/` | Pure logic without Android: `reduce(model, event, nowMs)`, `uiState()`, `nextDeadlineMs()`, and `IslandGeometry` with every size in pixels. New behaviour starts here, with a test |
| `data/` | Settings (DataStore), permissions, list of apps, small pure rules for notifications and media |
| `service/` | Notification listener, media sessions, system events, the two window hosts, `IslandControllerImpl` |
| `ui/island/` | The floating island: drawing and motion. All springs are in `Springs.kt` |
| `ui/family/`, `ui/settings/` | Colours, type and controls of the app's own screens, and the screens |

Events from Android go into the controller, which reduces them to a new `IslandModel` and publishes an `IslandUiState`. The window and the drawing both take their sizes from `IslandGeometry`.

## Two windows

| | Display over other apps (default) | Full touch (accessibility service) |
|---|---|---|
| Layer | Below the status bar | Above the status bar, the shade and the lock screen |
| Touch | The status bar takes every touch in its strip, so an invisible strip of 16 dp below it belongs to the pill | The whole island |

The accessibility service only carries the window and learns which app is in front. `canRetrieveWindowContent` is false, and it takes no gestures or keys. Since it lies above the lock screen, the island hides as soon as the screen goes off and returns only when the phone is unlocked.

## The camera

`DisplayCutout.getBoundingRectTop()` says where the camera is. Many phones report the area from the edge of the screen down instead of the hole. `holeOf()` uses the outline of the cutout if it is more exact; otherwise the hole is placed where it is on the Galaxy S24. `cameraFit` tells whether the camera is in the middle, and the app warns if not. The user can move and resize everything.

A **pill** has content only left and right of the camera and is equally wide on both sides. A **card** is wider and hangs from the top of the pill.

## What appears

- **Queue** (`IslandModel.queue`): the first activity is in the pill, the second in the circle. What starts goes to the front; messages and downloads join in second place. A ringing call always comes first.
- **Calls:** any `CallStyle` notification. Samsung's phone app gives no usable buttons, so with the optional permission the island uses `TelecomManager`.
- **Timers and recorders of Samsung** are read from extras of their notification that are not a public interface. If Samsung changes them, they disappear from the island and nothing else breaks.
- **Other activities:** stopwatches, navigation, transfers with progress and Android's live notifications. Anything else that lasts, only for apps the user chose.
- **Torch:** some phones show a system notification while the light is on. The island recognises it by its names (`data/Torch.kt`) and turns the light off itself, because the button of that notification may not react to other apps.
- **Messages:** only apps the user chose. Replies go to the notification's own `RemoteInput`.
- **Ringer:** Android reports a volume change and a mode change for the same slide; `RingerSlide` picks one.
- **Mimic**, another app of the author, gives its progress and questions in a private form (`AssistantLink.kt`).

Notification content is never stored or logged, and there is no `INTERNET` permission.

## Gestures

24 dp decide, while the finger is still down; a short flick counts when it lets go. A finger that moves slowly has twice the distance, to change one's mind. The island follows the finger from the start (`IslandShape.pull`).

## Practice

"How it works" runs examples in a model of its own through the same `reduce` (`core/Practice.kt`). While they show, the controller performs no action, so an example never reaches an app. A real call or question ends them.

## Limits

- Android does not allow the island on the always-on display, and apps may hide other apps' windows while they are open.
- A message shows twice if its app also has pop-ups. Only the user can turn those off.
- Text of one-time codes may be hidden from the island since Android 15.
- A normal window gets no touch on the status bar; only full touch does.
