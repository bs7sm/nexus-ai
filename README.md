# NEXUS AI 0.1 — Android Foundation

Local-first, open-source Android assistant foundation.

## Stack
- Kotlin 2.0.21, Android Gradle Plugin 8.7.3, JDK 17
- Jetpack Compose, Room 2.6.1 / SQLite
- ModelProvider abstraction; deterministic mock in Sprint 1
- No INTERNET permission, telemetry, analytics, or cloud API

## Build
Open this folder in Android Studio, install Android SDK Platform 35, and sync Gradle.
Run repository checks: `python3 scripts/verify_sprint1.py`
Run Android unit tests from Android Studio or `gradle :app:testDebugUnitTest`.

## Sprint 1 limitations
No real inference engine or model weights yet. The mock provider is explicitly marked as mock.
No agents, code execution, browser automation, or sandbox yet. Android APK compilation requires Android Studio/SDK.
