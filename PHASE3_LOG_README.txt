SBI QR - Phase 3 Log Function
Version: v1.00-04

[Implemented]
- Common LogEntry model
- Separate communication/debug log files
- Async file I/O on a single background executor
- Asia/Tokyo date-based daily retention
- Newest-first display (up to 2,000 entries per screen)
- Refresh, clipboard copy, confirmed clear
- Settings / Communication Log / Debug Log navigation for this development phase
- Debug log events for app startup, screen switching, and settings load/save

[Storage]
Internal storage:
  files/logs/communication_yyyyMMdd.log
  files/logs/debug_yyyyMMdd.log

[API for other modules]
LogUtil.communicationInfo(context, "message")
LogUtil.communicationWarning(context, "message")
LogUtil.communicationError(context, "message")
LogUtil.debugInfo(context, "message")
LogUtil.debugWarning(context, "message")
LogUtil.debugError(context, "message")

Never pass passwords, authentication tokens, or other secrets to LogUtil.

[Important]
- Network communication is not implemented in this phase.
- The connection-test button remains unimplemented as requested.
- QR / QR History tabs are not added yet.
- Java/Kotlin compile target remains 1.8 as in the accepted baseline.
- AndroidIDE build and device execution must be confirmed by the user.
