#### v1.1.3
- Revert dialog bring-to-front window re-attachment to avoid Compose/View state loss on detach

#### v1.1.2
- Preserve `FLAG_HARDWARE_ACCELERATED` when configuring modal flags and bringing windows to front (fixes `Software rendering doesn't support hardware bitmaps` crash)

#### v1.1.1
- Verify automated Maven Central release workflow

#### v1.1.0
- Support bringing clicked or dragged dialog window to front without flicker or lost touch events
- Upgrade dependencies (AGP 9.5.3, Gradle 9.6.0, Kotlin 2.5.0, JVM 21)

#### v1.0.0
first version