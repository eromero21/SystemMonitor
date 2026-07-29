# SystemMonitor

SystemMonitor is a lightweight JavaFX desktop app that uses OSHI to display real-time system information in a task-manager-style dashboard.

## Features

- Live CPU usage with per-core activity.
- Memory and swap usage summaries.
- Current process and thread counts.
- Top running processes sorted by CPU usage.
- Storage usage for mounted file systems.
- Disk read/write throughput.
- Network receive/send throughput and adapter details.
- Operating system, processor, and uptime information.

## Tech Stack

- Java 21
- JavaFX 21
- OSHI 6.8
- Gradle

## Run

```powershell
.\gradlew.bat run
```

## Build

```powershell
.\gradlew.bat build
```

The app refreshes system metrics once per second and keeps OSHI polling work off the JavaFX UI thread.
