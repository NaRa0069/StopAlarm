# Stop Alarm v0.6.0

Open this folder in Android Studio. The first Gradle sync needs internet for the pinned open-source MapLibre dependency. There is no paid API, billing account, sign-in, or cloud database.

The top-right sun/moon button switches between Light and Dark. The app remembers the choice, and switching does not stop an active trip.

1. Tap **Pick on map**. Pan and zoom the map under the fixed pin, then tap **Confirm stop**. Use **Find a town** on the map to jump to a place. If you've already selected a search result, recent destination, or coordinate pair on the main screen, the map opens there.
2. The map uses MapLibre Native with the OpenFreeMap public basemap. You need internet for live map tiles. The requested tile area goes to the map service; the app does not send ongoing GPS fixes or save your route. When the map is unavailable, use **Search places**, a recent destination or manual coordinates on the main screen.
3. Choose one or more alert distances and tap **Start trip**. With a destination selected, tracking works without map data. Allow precise location and notifications.
4. On Android 14 or newer, **Lock-screen alarm access** lets you grant Android's full-screen alarm permission. If the full-screen alert isn't allowed, the app still posts its urgent notification. Lock-screen notification settings, alarm volume, vibration and Do Not Disturb can affect delivery. **Battery settings** opens Android settings so you can allow unrestricted usage if your phone delays screen-off alerts. Stop Alarm holds a partial CPU wake lock while alerts are pending or ringing, not a display wake lock. Android Doze and phone-maker restrictions can still affect delivery.
5. Each checked distance alerts once following two fresh, accurate readings inside it. Tap **Silence alarm** in the app or alert notification to cancel repeating vibration; the next checked distance can still alert. **Stop tracking** stops GPS and any vibration. Stop the trip when you arrive.
6. **History** stores up to 12 destinations locally. **Alerts** stores the last 30 trip notifications locally (test alerts are not logged). Both lists can be cleared separately. No route history is retained. Start coordinates are no longer entered; the first accurate GPS reading becomes the start.

The greeting uses the device time locally. Weather requests have been removed.

**Test before riding:** Pick a reachable stop, check a suitable alert distance, start the trip while the app is open, then lock the phone, turn the display fully off and approach on a short walk while awake. Verify that the phone vibrates in your pocket. Straight-line distance may trigger on a nearby road; the app does not follow transit routes.
