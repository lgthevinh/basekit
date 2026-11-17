package agp.base.platform.jvm.dao;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public class DaoFile {
    private String rootPath;

    public DaoFile(String rootPath) {
        this.rootPath = rootPath;
    }

    public String getRootPath() {
        return rootPath;
    }

    public void setRootPath(String rootPath) {
        this.rootPath = rootPath;
    }

    public String readFile(String filePath) throws IOException {
        File file = new File(rootPath, filePath);
        if (!file.exists()) {
            return null;
        }
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            StringBuilder content = new StringBuilder();
            reader.lines().forEach(line -> content.append(line).append("\n"));
            return content.toString();
        }
    }

    public String readFile(String filePath, int offset, int limit) throws IOException {
        File file = new File(rootPath, filePath);
        if (!file.exists()) {
            return null;
        }
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(offset);
            byte[] buffer = new byte[limit];
            int bytesRead = raf.read(buffer);
            return bytesRead > 0 ? new String(buffer, 0, bytesRead) : "";
        }
    }

    public boolean writeFile(String filePath, String content, String fileExtension) throws IOException {
        File file = new File(rootPath, filePath);

        if (!file.getParentFile().mkdirs()) {
            return false;
        }

        Path target = file.toPath();
        Path temp = Files.createTempFile(target.getParent(), ".tmp-", "." + fileExtension);
        try {
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(temp.toFile()))) {
                writer.write(content);
            }
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
            return true;
        }  catch (Exception e) {
            Files.deleteIfExists(temp);
            throw e;
        }
    }

    public boolean writeJsonFile(String filePath, String content) throws IOException {
        return writeFile(filePath, content, "json");
    }
}
