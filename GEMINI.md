# NoteUp Repository Guidelines

- **Build Editor**: Run `npm run build` in `editor-web/` whenever editing `editor-web/src/**` so `app/src/main/assets/editor/` stays in sync.
- **Build & Test Android**: Run `./gradlew testDebugUnitTest assembleDebug` from the repository root.
- **Long-Running Commands**: Set a 180-second heartbeat (`NotificationTimeoutSeconds: 180` on `run_command`) for Gradle builds, npm installs, and test suites that may take longer than a couple of minutes.
- **Local-First Sync Readiness**: Keep UUID primary keys, `updatedAt`, `deletedAt` tombstones, and `syncState` fields intact across Room entities.
