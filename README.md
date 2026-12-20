# Stop Alarm v0.5.0

Open this folder in Android Studio. The first Gradle sync needs internet for the pinned open-source MapLibre dependency. There is no paid API, billing account, sign-in, or cloud database.

The top-right sun/moon button switches between Light and Dark. The app remembers the choice, and switching does not stop an active trip.

1. Tap **Pick on map**. Pan and zoom the map under the fixed pin, then tap **Confirm stop**. Use **Find a town** on the map to jump to a place. If you've already selected a search result, recent destination, or coordinate pair on the main screen, the map opens there.
2. The map uses MapLibre Native with the OpenFreeMap public basemap. You need internet for live map tiles. The requested tile area goes to the map service; the app does not send ongoing GPS fixes or save your route. When the map is unavailable, use **Search places**, a recent destination or manual coordinates on the main screen.
3. Choose one or more alert distances and tap **Start trip**. With a destination selected, tracking works without map data. Allow precise location and notifications.
4. On Android 14 or newer, **Lock-screen alarm access** lets you grant Android's full-screen alarm permission. If the full-screen alert isn't allowed, the app still posts its urgent notification. Lock-screen notification settings, alarm volume, vibration and Do Not Disturb can affect delivery.
5. Each checked distance alerts once following two fresh, accurate readings inside it. Tap **Silence alarm** to cancel the repeating vibration; the next checked distance can still alert. **Stop tracking** stops GPS and any vibration. Tracking also times out after four hours.
6. **History** stores up to 12 destinations locally. **Alerts** stores the last 30 trip notifications locally (test alerts are not logged). Both lists can be cleared separately. No route history is retained. Start coordinates are no longer entered; the first accurate GPS reading becomes the start.

The weather panel shows current modeled conditions for the selected destination. Open-Meteo is used on its no-account, no-key, non-commercial endpoint (data licensed CC BY 4.0). Only the rounded destination latitude and longitude are sent for weather; not your live GPS position or route. Without internet or if the weather service is unavailable, the app shows Unavailable and GPS alarms continue.

**Test before riding:** Pick a reachable stop, check a suitable alert distance, start the trip while the app is open, then lock the phone and approach on a short walk while awake. Verify that the phone vibrates in your pocket. Straight-line distance may trigger on a nearby road; the app does not follow transit routes.
