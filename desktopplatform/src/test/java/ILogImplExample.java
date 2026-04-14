import org.thingai.platform.log.ILogImpl;

/**
 * Example usage of ILogImpl with file logging.
 * 
 * This example demonstrates how to initialize and use the ILogImpl logger
 * with file logging capabilities.
 */
public class ILogImplExample {

    public static void main(String[] args) {
        // Example 1: Initialize with default settings (logs directory, file logging enabled)
        ILogImpl logger = ILogImpl.initialize();
        
        // Enable logging globally
        ILogImpl.ENABLE_LOGGING = true;
        ILogImpl.logLevel = ILogImpl.DEBUG;
        
        // Now all ILog.* calls will use ILogImpl and write to file
        org.thingai.base.log.ILog.d("Example", "Debug message");
        org.thingai.base.log.ILog.i("Example", "Info message");
        org.thingai.base.log.ILog.w("Example", "Warning message");
        org.thingai.base.log.ILog.e("Example", "Error message");
        
        System.out.println("Log file created at: " + logger.getLogFilePath());
        
        // Example 2: Initialize with custom directory
        ILogImpl customLogger = ILogImpl.initialize("custom/log/path", true);
        
        // Example 3: Enable/disable file logging at runtime
        logger.setEnableFileLogging(false); // Disable file logging
        logger.setEnableFileLogging(true);  // Re-enable file logging
        
        // Example 4: Check if file logging is enabled
        if (logger.isFileLoggingEnabled()) {
            System.out.println("File logging is active");
        }
        
        // Example 5: Application shutdown - cleanup resources
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            logger.close();
            System.out.println("Logger closed gracefully");
        }));
        
        // Simulate some work
        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
    
    /**
     * Example integration in a service startup
     */
    public static class ServiceExample {
        private ILogImpl logger;
        
        public void start() {
            // Initialize logger when service starts
            logger = ILogImpl.initialize("service/logs", true);
            ILogImpl.ENABLE_LOGGING = true;
            ILogImpl.logLevel = ILogImpl.INFO;
            
            org.thingai.base.log.ILog.i("Service", "Service started");
            
            // Your service logic here...
        }
        
        public void stop() {
            org.thingai.base.log.ILog.i("Service", "Service stopping");
            
            // Cleanup logger on shutdown
            if (logger != null) {
                logger.close();
            }
        }
    }
}
