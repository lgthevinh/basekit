package org.thingai.base;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public abstract class Service {

    private final String name;
    private String version = "1.0.0";
    private String appDirName;
    private String configFile = "config.properties";
    private String logFile = "application.log";
    private String appDir;
    private boolean initialized = false;

    protected Service(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Service name must not be null or empty");
        }
        this.name = name;
        this.appDirName = name;
    }

    public void init() {
        if (initialized) {
            return;
        }
        initialized = true;

        String home = System.getProperty("user.home");
        appDir = Paths.get(home, ".thingai", appDirName).toString();

        Path appDirPath = Paths.get(appDir);
        Path configFilePath = Paths.get(appDir, configFile);
        Path logFilePath = Paths.get(appDir, logFile);
        try {
            if (!Files.exists(appDirPath)) {
                Files.createDirectories(appDirPath);
            }
            if (!Files.exists(configFilePath)) {
                Files.createFile(configFilePath);
            }
            if (!Files.exists(logFilePath)) {
                Files.createFile(logFilePath);
            }
        } catch (Exception e) {
            throw new RuntimeException(
                    "Failed to create application directories or files: " + e.getMessage(), e);
        }

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("[Service] Shutdown hook triggered for: " + name);
            shutdown();
        }, "shutdown-hook-" + name));

        onServiceInit();
    }

    public void shutdown() {
        onServiceShutdown();
    }

    protected abstract void onServiceInit();

    protected void onServiceShutdown() {
        // Override to perform cleanup (close DB connections, flush logs, etc.)
    }

    // ── Getters ──────────────────────────────────────────────────────────

    public String getName() {
        return name;
    }

    public String getVersion() {
        return version;
    }

    public String getAppDirName() {
        return appDirName;
    }

    public String getConfigFile() {
        return configFile;
    }

    public String getLogFile() {
        return logFile;
    }

    public String getAppDir() {
        return appDir;
    }

    public boolean isInitialized() {
        return initialized;
    }

    // ── Setters (must be called before init()) ───────────────────────────

    public void setVersion(String version) {
        checkNotInitialized();
        this.version = version;
    }

    public void setAppDirName(String appDirName) {
        checkNotInitialized();
        this.appDirName = appDirName;
    }

    public void setConfigFile(String configFile) {
        checkNotInitialized();
        this.configFile = configFile;
    }

    public void setLogFile(String logFile) {
        checkNotInitialized();
        this.logFile = logFile;
    }

    private void checkNotInitialized() {
        if (initialized) {
            throw new IllegalStateException("Cannot modify Service after init() has been called");
        }
    }
}
