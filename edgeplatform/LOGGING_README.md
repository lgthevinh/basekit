# ILogImpl - File Logging Implementation

## Overview

`ILogImpl` is a complete implementation of the `ILog` abstract class that adds file logging capabilities to the ThingAI platform. It creates a new log file every time the service starts with a timestamped filename format.

## Features

- ✅ **Automatic Log File Creation**: Creates a new log file on each service start
- ✅ **Timestamped Filenames**: Log files use format `log-{datetime}.txt` (e.g., `log-20260301-143025.txt`)
- ✅ **Asynchronous Writing**: Logs are written to file in a separate thread to avoid blocking
- ✅ **Console + File Logging**: Logs appear in both console and file simultaneously
- ✅ **Runtime Configuration**: Enable/disable file logging without restarting
- ✅ **Thread-Safe**: Uses concurrent queue for safe multi-threaded logging
- ✅ **Graceful Shutdown**: Properly flushes and closes file on application exit

## File Locations

- **Implementation**: `desktopplatform/src/main/java/org/thingai/platform/log/ILogImpl.java`
- **Base Interface**: `src/main/java/org/thingai/base/log/ILog.java`
- **Example**: `desktopplatform/src/main/java/org/thingai/platform/log/ILogImplExample.java`

## Log File Format

### Filename Format
```
log-yyyyMMdd-HHmmss.txt
```
Example: `log-20260301-143025.txt`

### Log Entry Format
```
[yyyy-MM-dd HH:mm:ss.SSS] LEVEL - TAG: message
```
Example:
```
[2026-03-01 14:30:25.123] INFO - Service: Service started
[2026-03-01 14:30:25.456] DEBUG - DaoSqlite: Executing query: SELECT * FROM users;
[2026-03-01 14:30:25.789] ERROR - NetworkClient: Connection failed
```

## Usage

### Basic Initialization

```java
// Initialize with default settings (logs in "logs" directory)
ILogImpl logger = ILogImpl.initialize();

// Enable logging
ILog.ENABLE_LOGGING = true;
ILog.logLevel = ILog.DEBUG;

// Use normal ILog methods - they now write to file too
ILog.d("MyTag", "Debug message");
ILog.i("MyTag", "Info message");
ILog.w("MyTag", "Warning message");
ILog.e("MyTag", "Error message");
```

### Custom Directory

```java
// Initialize with custom log directory
ILogImpl logger = ILogImpl.initialize("custom/log/path", true);
```

### Service Integration

```java
public class MyService {
    private ILogImpl logger;
    
    public void start() {
        // Initialize logger when service starts
        logger = ILogImpl.initialize("service/logs", true);
        ILog.ENABLE_LOGGING = true;
        ILog.logLevel = ILog.INFO;
        
        ILog.i("Service", "Service started");
        
        // Add shutdown hook for graceful cleanup
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            logger.close();
        }));
    }
    
    public void stop() {
        ILog.i("Service", "Service stopping");
        logger.close();
    }
}
```

### Runtime Configuration

```java
// Disable file logging at runtime
logger.setEnableFileLogging(false);

// Re-enable file logging
logger.setEnableFileLogging(true);

// Check status
if (logger.isFileLoggingEnabled()) {
    System.out.println("File logging active");
}

// Get log file path
String logPath = logger.getLogFilePath();
System.out.println("Logs at: " + logPath);
```

## Configuration Options

### Constructor Parameters

```java
ILogImpl(String logDirectory, boolean enableFileLogging)
```

- **logDirectory**: Directory where log files will be stored
- **enableFileLogging**: Whether to enable file logging immediately

### Static Methods

```java
ILogImpl.initialize()                                    // Default: "logs", enabled
ILogImpl.initialize(String dir, boolean enabled)         // Custom settings
```

### Runtime Methods

```java
logger.setEnableFileLogging(boolean enable)     // Toggle file logging
logger.isFileLoggingEnabled()                   // Check status
logger.getLogFilePath()                         // Get current log file path
logger.close()                                  // Cleanup resources
```

## Architecture

### Thread Model

1. **Main Thread**: Logs are queued instantly without blocking
2. **Writer Thread**: Background daemon thread processes queue and writes to file
3. **Shutdown**: Writer thread drains queue before exit (up to 5 seconds)

### Queue System

- Uses `LinkedBlockingQueue` for thread-safe log queuing
- Non-blocking offer operations
- Automatic flushing after each write for immediate disk persistence

### Resource Management

- BufferedWriter for efficient I/O
- Automatic flush after each log entry
- Graceful shutdown with resource cleanup
- Exception handling prevents log failures from crashing the app

## Log Levels

```java
ILog.DEBUG = 1   // Detailed debugging information
ILog.INFO = 2    // General informational messages
ILog.WARN = 3    // Warning messages
ILog.ERROR = 4   // Error messages
```

Set log level:
```java
ILog.logLevel = ILog.INFO;  // Only INFO, WARN, and ERROR will be logged
```

## Best Practices

1. **Initialize Early**: Initialize the logger at application startup
2. **Shutdown Hook**: Always add a shutdown hook to properly close the logger
3. **Directory Permissions**: Ensure the log directory is writable
4. **Disk Space**: Monitor disk space in production environments
5. **Log Rotation**: Consider implementing external log rotation for long-running services

## Example Log Output

### Console Output
```
INFO: Service: Application started
DEBUG: DaoSqlite: Executing query: SELECT * FROM users;
ERROR: NetworkClient: Connection timeout after 30s
```

### File Output (log-20260301-143025.txt)
```
[2026-03-01 14:30:25.123] INFO - Service: Application started
[2026-03-01 14:30:25.456] DEBUG - DaoSqlite: Executing query: SELECT * FROM users;
[2026-03-01 14:30:26.789] ERROR - NetworkClient: Connection timeout after 30s
```

## Error Handling

The implementation includes comprehensive error handling:

- **File Creation Failure**: Falls back to console-only logging
- **Write Failures**: Logged to System.err, doesn't crash the app
- **Queue Full**: Uses unbounded queue to prevent blocking
- **Thread Interruption**: Properly handles interrupts during shutdown

## Performance Considerations

- **Async Writing**: Main thread never blocks on I/O
- **Buffered I/O**: Uses BufferedWriter for efficient file operations
- **Immediate Flush**: Each log entry is flushed immediately for reliability
- **Daemon Thread**: Writer thread doesn't prevent JVM shutdown

## Migration from Existing Code

No code changes needed! Existing code using `ILog.d()`, `ILog.i()`, etc. will automatically use file logging once initialized:

```java
// Before: Only console logging
ILog.ENABLE_LOGGING = true;
ILog.d("Tag", "Message");  // Only to console

// After: Initialize once at startup
ILogImpl.initialize();
ILog.ENABLE_LOGGING = true;
ILog.d("Tag", "Message");  // Now goes to console AND file
```

## Troubleshooting

### Logs not appearing in file

1. Check if file logging is enabled: `logger.isFileLoggingEnabled()`
2. Verify `ILog.ENABLE_LOGGING = true` is set
3. Check log level: `ILog.logLevel` must be set appropriately
4. Ensure directory is writable

### File not created

1. Verify directory permissions
2. Check disk space
3. Review console for error messages

### Performance issues

1. Consider disabling DEBUG level logs in production
2. Implement external log rotation
3. Monitor disk I/O
