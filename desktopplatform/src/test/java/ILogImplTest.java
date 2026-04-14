import org.thingai.base.log.ILog;
import org.thingai.platform.log.ILogImpl;

/**
 * Simple test to verify ILogImpl functionality.
 * Run this to see file logging in action.
 */
public class ILogImplTest {
    
    public static void main(String[] args) {
        System.out.println("=== ILogImpl Test ===\n");
        
        // Test 1: Initialize with default settings
        System.out.println("Test 1: Initializing logger with default settings...");
        ILogImpl logger = ILogImpl.initialize("test-logs", true);
        ILog.ENABLE_LOGGING = true;
        ILog.logLevel = ILog.DEBUG;
        
        System.out.println("Log file created at: " + logger.getLogFilePath());
        System.out.println("File logging enabled: " + logger.isFileLoggingEnabled());
        System.out.println();
        
        // Test 2: Log messages at different levels
        System.out.println("Test 2: Logging messages at all levels...");
        ILog.d("Test", "This is a DEBUG message");
        ILog.i("Test", "This is an INFO message");
        ILog.w("Test", "This is a WARN message");
        ILog.e("Test", "This is an ERROR message");
        System.out.println();
        
        // Test 3: Multiple arguments
        System.out.println("Test 3: Logging with multiple arguments...");
        ILog.i("Test", "User", "John", "logged in from", "192.168.1.1");
        System.out.println();
        
        // Test 4: Disable and re-enable file logging
        System.out.println("Test 4: Toggling file logging...");
        logger.setEnableFileLogging(false);
        System.out.println("File logging disabled: " + !logger.isFileLoggingEnabled());
        ILog.i("Test", "This message should NOT be in the file");
        
        logger.setEnableFileLogging(true);
        System.out.println("File logging re-enabled: " + logger.isFileLoggingEnabled());
        ILog.i("Test", "This message SHOULD be in the file");
        System.out.println();
        
        // Test 5: Log level filtering
        System.out.println("Test 5: Testing log level filtering...");
        ILog.logLevel = ILog.WARN;
        System.out.println("Log level set to WARN");
        ILog.d("Test", "DEBUG - should NOT appear");
        ILog.i("Test", "INFO - should NOT appear");
        ILog.w("Test", "WARN - SHOULD appear");
        ILog.e("Test", "ERROR - SHOULD appear");
        System.out.println();
        
        // Reset log level
        ILog.logLevel = ILog.DEBUG;
        
        // Test 6: Stress test with multiple rapid logs
        System.out.println("Test 6: Stress test with 100 rapid log entries...");
        long startTime = System.currentTimeMillis();
        for (int i = 0; i < 100; i++) {
            ILog.i("StressTest", "Log entry number", String.valueOf(i));
        }
        long endTime = System.currentTimeMillis();
        System.out.println("Completed in " + (endTime - startTime) + "ms");
        System.out.println();
        
        // Test 7: Verify file exists
        System.out.println("Test 7: Verifying log file exists...");
        java.io.File logFile = new java.io.File(logger.getLogFilePath());
        System.out.println("File exists: " + logFile.exists());
        System.out.println("File size: " + logFile.length() + " bytes");
        System.out.println("File path: " + logFile.getAbsolutePath());
        System.out.println();
        
        // Wait a moment for async writes to complete
        System.out.println("Waiting for async writes to complete...");
        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        
        // Test 8: Cleanup
        System.out.println("Test 8: Closing logger...");
        logger.close();
        System.out.println("Logger closed successfully");
        System.out.println();
        
        // Final summary
        System.out.println("=== Test Complete ===");
        System.out.println("Please check the log file to verify all messages were written:");
        System.out.println(logFile.getAbsolutePath());
        
        // Print expected vs actual
        System.out.println("\nExpected in file:");
        System.out.println("- All DEBUG, INFO, WARN, ERROR messages from tests 2, 3");
        System.out.println("- 'This message SHOULD be in the file' from test 4");
        System.out.println("- WARN and ERROR messages from test 5");
        System.out.println("- 100 log entries from stress test");
        System.out.println("\nNOT expected in file:");
        System.out.println("- 'This message should NOT be in the file' from test 4");
        System.out.println("- DEBUG and INFO messages from test 5");
    }
}
