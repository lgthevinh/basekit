package org.thingai.platform.log;

import org.thingai.base.log.ILog;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Implementation of ILog with file logging capabilities.
 * Creates a new log file on each service start with format: log-{datetime}.txt
 * Logs are written asynchronously to avoid blocking the main thread.
 */
public class ILogImpl extends ILog {
    private static final String LOG_FILE_PREFIX = "log-";
    private static final String LOG_FILE_EXTENSION = ".txt";
    private static final DateTimeFormatter FILE_NAME_FORMATTER  = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter LOG_ENTRY_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final String logDirectory;
    private final File logFile;
    private final BlockingQueue<String> logQueue;
    private final AtomicBoolean running;
    private volatile Thread logWriterThread;
    private volatile BufferedWriter writer;
    private volatile boolean enableFileLogging;

    /**
     * Creates a new ILogImpl instance with file logging.
     *
     * @param logDirectory The directory where log files will be stored
     * @param enableFileLogging Whether to enable file logging
     */
    public ILogImpl(String logDirectory, boolean enableFileLogging) {
        this.logDirectory = logDirectory;
        this.logQueue = new LinkedBlockingQueue<>();
        this.running = new AtomicBoolean(false);

        File dir = new File(logDirectory);
        if (!dir.exists()) {
            dir.mkdirs();
        }

        String timestamp = LocalDateTime.now().format(FILE_NAME_FORMATTER);
        String fileName = LOG_FILE_PREFIX + timestamp + LOG_FILE_EXTENSION;
        this.logFile = new File(dir, fileName);

        this.enableFileLogging = enableFileLogging;
        if (enableFileLogging) {
            startFileLogging(/*writeStartupBanner=*/true);
        }

        // Once an impl is installed, logging is on by default.
        // The caller can still flip ENABLE_LOGGING back off if desired.
        ILog.ENABLE_LOGGING = true;

        ILog.instance = this;
    }

    // ── File writer lifecycle ────────────────────────────────────────────

    private synchronized void startFileLogging(boolean writeStartupBanner) {
        if (writer != null) {
            return; // already running
        }
        try {
            this.writer = new BufferedWriter(
                    new OutputStreamWriter(
                            new FileOutputStream(logFile, /*append=*/true),
                            StandardCharsets.UTF_8));
            if (writeStartupBanner) {
                writeLogEntry("INFO", "ILogImpl", "Log file opened: " + logFile.getAbsolutePath());
            }
        } catch (IOException e) {
            System.err.println("Failed to open log file: " + e.getMessage());
            this.writer = null;
            this.enableFileLogging = false;
            return;
        }

        if (running.compareAndSet(false, true)) {
            Thread t = new Thread(this::processLogQueue, "LogWriter");
            t.setDaemon(true);
            this.logWriterThread = t;
            t.start();
        }
    }

    private synchronized void stopFileLogging() {
        running.set(false);
        Thread t = logWriterThread;
        if (t != null) {
            try {
                t.join(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            logWriterThread = null;
        }
        if (writer != null) {
            try {
                writer.flush();
                writer.close();
            } catch (IOException e) {
                System.err.println("Failed to close log file: " + e.getMessage());
            }
            writer = null;
        }
    }

    /**
     * Process log queue and write to file asynchronously.
     */
    private void processLogQueue() {
        while (running.get() || !logQueue.isEmpty()) {
            try {
                String logEntry = logQueue.poll(100, TimeUnit.MILLISECONDS);
                BufferedWriter w = this.writer;
                if (logEntry != null && w != null) {
                    w.write(logEntry);
                    w.newLine();
                    w.flush();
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
     * Queue a formatted log entry for async file write.
     */
    private void writeLogEntry(String level, String tag, String message) {
        if (!enableFileLogging || writer == null) {
            return;
        }
        String timestamp = LocalDateTime.now().format(LOG_ENTRY_FORMATTER);
        String logEntry = String.format("[%s] %s - %s: %s", timestamp, level, tag, message);
        logQueue.offer(logEntry); // queue is unbounded; offer never blocks / never fails
    }

    // ── ILog contract ────────────────────────────────────────────────────

    @Override
    public void debug(String tag, String... messages) {
        if (ENABLE_LOGGING && LOG_LEVEL <= DEBUG) {
            String message = String.join(" ", messages);
            System.out.println("DEBUG: " + tag + ": " + message);
            writeLogEntry("DEBUG", tag, message);
        }
    }

    @Override
    public void info(String tag, String... messages) {
        if (ENABLE_LOGGING && LOG_LEVEL <= INFO) {
            String message = String.join(" ", messages);
            System.out.println("INFO: " + tag + ": " + message);
            writeLogEntry("INFO", tag, message);
        }
    }

    @Override
    public void warn(String tag, String... messages) {
        if (ENABLE_LOGGING && LOG_LEVEL <= WARN) {
            String message = String.join(" ", messages);
            System.out.println("WARN: " + tag + ": " + message);
            writeLogEntry("WARN", tag, message);
        }
    }

    @Override
    public void error(String tag, String... messages) {
        if (ENABLE_LOGGING && LOG_LEVEL <= ERROR) {
            String message = String.join(" ", messages);
            System.err.println("ERROR: " + tag + ": " + message);
            writeLogEntry("ERROR", tag, message);
        }
    }

    @Override
    protected void error(String tag, String message, Throwable t) {
        if (ENABLE_LOGGING && LOG_LEVEL <= ERROR) {
            String trace = stackTrace(t);
            System.err.println("ERROR: " + tag + ": " + message);
            if (t != null) t.printStackTrace(System.err);
            writeLogEntry("ERROR", tag, message + (trace.isEmpty() ? "" : "\n" + trace));
        }
    }

    private static String stackTrace(Throwable t) {
        if (t == null) return "";
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    // ── Runtime controls ─────────────────────────────────────────────────

    /**
     * Enable or disable file logging at runtime. When switching from disabled
     * to enabled, the file writer and async log thread are started lazily.
     */
    public synchronized void setEnableFileLogging(boolean enable) {
        if (enable == this.enableFileLogging && (!enable || writer != null)) {
            return;
        }
        this.enableFileLogging = enable;
        if (enable) {
            startFileLogging(/*writeStartupBanner=*/false);
        } else {
            stopFileLogging();
        }
    }

    public String getLogFilePath() {
        return logFile.getAbsolutePath();
    }

    public boolean isFileLoggingEnabled() {
        return enableFileLogging;
    }

    public String getLogDirectory() {
        return logDirectory;
    }

    /**
     * Close the log file, stop the async writer, and deregister from {@link ILog}.
     * Subsequent {@code ILog.d/i/w/e} calls will fall back to the no-instance path
     * unless a new implementation is installed.
     */
    public void close() {
        stopFileLogging();
        if (ILog.instance == this) {
            ILog.instance = null;
        }
    }

    // ── Static init (thread-safe) ────────────────────────────────────────

    public static ILogImpl initialize() {
        return initialize("logs", true);
    }

    /**
     * Initialize the logger with custom settings. Idempotent: if an
     * {@link ILogImpl} is already registered, it is returned unchanged.
     */
    public static synchronized ILogImpl initialize(String logDirectory, boolean enableFileLogging) {
        if (instance instanceof ILogImpl) {
            return (ILogImpl) instance;
        }
        return new ILogImpl(logDirectory, enableFileLogging);
    }
}
