package org.thingai.platform.log;

import org.thingai.base.log.ILog;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Implementation of ILog with file logging capabilities.
 * Creates a new log file on each service start with format: log-{datetime}.txt
 * Logs are written asynchronously to avoid blocking the main thread.
 */
public class ILogImpl extends ILog {
    private static final String LOG_FILE_PREFIX = "log-";
    private static final String LOG_FILE_EXTENSION = ".txt";
    private static final DateTimeFormatter FILE_NAME_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter LOG_ENTRY_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    
    private final String logDirectory;
    private final File logFile;
    private final BlockingQueue<String> logQueue;
    private final Thread logWriterThread;
    private final AtomicBoolean running;
    private BufferedWriter writer;
    private boolean enableFileLogging;

    /**
     * Creates a new ILogImpl instance with file logging.
     * 
     * @param logDirectory The directory where log files will be stored
     * @param enableFileLogging Whether to enable file logging
     */
    public ILogImpl(String logDirectory, boolean enableFileLogging) {
        this.logDirectory = logDirectory;
        this.enableFileLogging = enableFileLogging;
        this.logQueue = new LinkedBlockingQueue<>();
        this.running = new AtomicBoolean(false);

        // Create log directory if it doesn't exist
        File dir = new File(logDirectory);
        if (!dir.exists()) {
            dir.mkdirs();
        }

        // Create log file with datetime
        String timestamp = LocalDateTime.now().format(FILE_NAME_FORMATTER);
        String fileName = LOG_FILE_PREFIX + timestamp + LOG_FILE_EXTENSION;
        this.logFile = new File(dir, fileName);

        // Initialize file writer if file logging is enabled
        if (enableFileLogging) {
            try {
                this.writer = new BufferedWriter(new FileWriter(logFile, true));
                writeLogEntry("INFO", "ILogImpl", "Log file created: " + logFile.getAbsolutePath());
            } catch (IOException e) {
                System.err.println("Failed to create log file: " + e.getMessage());
                this.enableFileLogging = false;
            }
        }

        // Start async log writer thread
        if (enableFileLogging) {
            this.running.set(true);
            this.logWriterThread = new Thread(this::processLogQueue, "LogWriter");
            this.logWriterThread.setDaemon(true);
            this.logWriterThread.start();
        } else {
            this.logWriterThread = null;
        }

        // Set this as the instance
        ILog.instance = this;
    }

    /**
     * Process log queue and write to file asynchronously.
     */
    private void processLogQueue() {
        while (running.get() || !logQueue.isEmpty()) {
            try {
                String logEntry = logQueue.poll(100, java.util.concurrent.TimeUnit.MILLISECONDS);
                if (logEntry != null && writer != null) {
                    writer.write(logEntry);
                    writer.newLine();
                    writer.flush();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (IOException e) {
                System.err.println("Failed to write log entry: " + e.getMessage());
            }
        }
    }

    /**
     * Write a log entry to the file.
     */
    private void writeLogEntry(String level, String tag, String message) {
        if (!enableFileLogging || writer == null) {
            return;
        }

        String timestamp = LocalDateTime.now().format(LOG_ENTRY_FORMATTER);
        String logEntry = String.format("[%s] %s - %s: %s", timestamp, level, tag, message);
        
        try {
            logQueue.offer(logEntry);
        } catch (Exception e) {
            System.err.println("Failed to queue log entry: " + e.getMessage());
        }
    }

    /**
     * Log debug message.
     */
    public void debug(String tag, String... messages) {
        String message = String.join(" ", messages);
        if (ENABLE_LOGGING && logLevel <= DEBUG) {
            System.out.println("DEBUG: " + tag + ": " + message);
            writeLogEntry("DEBUG", tag, message);
        }
    }

    /**
     * Log info message.
     */
    public void info(String tag, String... messages) {
        String message = String.join(" ", messages);
        if (ENABLE_LOGGING && logLevel <= INFO) {
            System.out.println("INFO: " + tag + ": " + message);
            writeLogEntry("INFO", tag, message);
        }
    }

    /**
     * Log warning message.
     */
    public void warn(String tag, String... messages) {
        String message = String.join(" ", messages);
        if (ENABLE_LOGGING && logLevel <= WARN) {
            System.out.println("WARN: " + tag + ": " + message);
            writeLogEntry("WARN", tag, message);
        }
    }

    /**
     * Log error message.
     */
    public void error(String tag, String... messages) {
        String message = String.join(" ", messages);
        if (ENABLE_LOGGING && logLevel <= ERROR) {
            System.err.println("ERROR: " + tag + ": " + message);
            writeLogEntry("ERROR", tag, message);
        }
    }

    /**
     * Enable or disable file logging at runtime.
     */
    public void setEnableFileLogging(boolean enable) {
        this.enableFileLogging = enable;
        if (enable && writer == null) {
            try {
                this.writer = new BufferedWriter(new FileWriter(logFile, true));
            } catch (IOException e) {
                System.err.println("Failed to enable file logging: " + e.getMessage());
                this.enableFileLogging = false;
            }
        }
    }

    /**
     * Get the log file path.
     */
    public String getLogFilePath() {
        return logFile.getAbsolutePath();
    }

    /**
     * Check if file logging is enabled.
     */
    public boolean isFileLoggingEnabled() {
        return enableFileLogging;
    }

    /**
     * Close the log file and cleanup resources.
     * This should be called when the application is shutting down.
     */
    public void close() {
        running.set(false);
        
        if (logWriterThread != null) {
            try {
                logWriterThread.join(5000); // Wait up to 5 seconds for thread to finish
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        if (writer != null) {
            try {
                writer.flush();
                writer.close();
            } catch (IOException e) {
                System.err.println("Failed to close log file: " + e.getMessage());
            }
        }
    }

    /**
     * Initialize the logger with default settings.
     * Creates logs in the "logs" directory with file logging enabled.
     */
    public static ILogImpl initialize() {
        return initialize("logs", true);
    }

    /**
     * Initialize the logger with custom settings.
     * 
     * @param logDirectory The directory where log files will be stored
     * @param enableFileLogging Whether to enable file logging
     * @return The initialized ILogImpl instance
     */
    public static ILogImpl initialize(String logDirectory, boolean enableFileLogging) {
        if (instance instanceof ILogImpl) {
            return (ILogImpl) instance;
        }
        return new ILogImpl(logDirectory, enableFileLogging);
    }
}
