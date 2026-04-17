package org.thingai.sdk.ai.vector;

import org.thingai.base.log.ILog;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Locates, extracts, and caches the bundled SQLite vector extension native for the
 * current OS/arch.
 *
 * <p>SQLite's {@code load_extension} requires a real filesystem path, so the library is
 * copied from {@code aisdk.jar!/native/<triplet>/vector.<ext>} into a cache directory
 * on first use. The returned path is <b>without</b> the platform suffix — SQLite appends
 * {@code .so}, {@code .dll}, or {@code .dylib} itself.
 *
 * <p>Supported triplets (as shipped today):
 * <ul>
 *   <li>{@code linux-x86_64}</li>
 *   <li>{@code linux-aarch64}</li>
 *   <li>{@code windows-x86_64}</li>
 * </ul>
 */
public final class NativeVectorExtension {
    private static final String TAG = "NativeVectorExtension";
    private static final String LIB_BASENAME = "vector";
    private static final List<String> SUPPORTED = Arrays.asList(
            "linux-x86_64",
            "linux-aarch64",
            "windows-x86_64"
    );

    private static volatile String cachedBasePath;

    private NativeVectorExtension() {}

    /**
     * Extract (if needed) and return the absolute filesystem base path — without the
     * platform suffix — suitable for {@code SELECT load_extension(&lt;path&gt;)}.
     *
     * @throws UnsupportedOperationException if the current OS/arch has no bundled binary
     * @throws IllegalStateException if extraction fails
     */
    public static String extract() {
        String local = cachedBasePath;
        if (local != null) {
            return local;
        }
        synchronized (NativeVectorExtension.class) {
            if (cachedBasePath != null) {
                return cachedBasePath;
            }
            cachedBasePath = doExtract();
            return cachedBasePath;
        }
    }

    private static String doExtract() {
        String triplet = detectTriplet();
        String fileName = fileNameFor(triplet);
        String resourcePath = "/native/" + triplet + "/" + fileName;

        try (InputStream in = NativeVectorExtension.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new UnsupportedOperationException(
                        "No bundled vector extension for triplet '" + triplet
                                + "'. Supported: " + SUPPORTED
                                + ". Either add the binary under aisdk/src/main/resources"
                                + resourcePath + " or use DaoVectorSqlite(dbPath, extPath).");
            }

            byte[] bytes = readAll(in);
            String digest = sha256Hex(bytes);

            Path cacheDir = resolveCacheDir(triplet, digest);
            Files.createDirectories(cacheDir);
            Path target = cacheDir.resolve(fileName);

            if (!Files.exists(target) || Files.size(target) != bytes.length) {
                // Atomic publish: write to sibling temp file, then rename.
                Path tmp = Files.createTempFile(cacheDir, fileName + ".", ".part");
                Files.write(tmp, bytes);
                try {
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException atomicFailed) {
                    // Some filesystems (e.g. Windows across volumes) reject ATOMIC_MOVE
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }

            // Return path WITHOUT suffix — SQLite appends .so/.dll/.dylib
            String base = target.toAbsolutePath().toString();
            int dot = base.lastIndexOf('.');
            if (dot > 0) {
                base = base.substring(0, dot);
            }
            base = base.replace("\\", "/");
            ILog.d(TAG, "extracted: ", base);
            return base;
        } catch (UnsupportedOperationException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to extract native vector extension", e);
        }
    }

    static String detectTriplet() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);

        String osTag;
        if (os.contains("win"))                          osTag = "windows";
        else if (os.contains("linux"))                   osTag = "linux";
        else if (os.contains("mac") || os.contains("darwin")) osTag = "darwin";
        else                                             osTag = os;

        String archTag;
        if (arch.equals("amd64") || arch.equals("x86_64")) archTag = "x86_64";
        else if (arch.equals("aarch64") || arch.equals("arm64")) archTag = "aarch64";
        else                                                     archTag = arch;

        return osTag + "-" + archTag;
    }

    private static String fileNameFor(String triplet) {
        if (triplet.startsWith("windows-")) return LIB_BASENAME + ".dll";
        if (triplet.startsWith("darwin-"))  return "lib" + LIB_BASENAME + ".dylib";
        return LIB_BASENAME + ".so"; // linux and anything unix-like
    }

    private static Path resolveCacheDir(String triplet, String digest) {
        String tmp = System.getProperty("java.io.tmpdir");
        Path primary = Paths.get(tmp, "thingai-aisdk", "native", triplet, digest.substring(0, 12));
        try {
            Files.createDirectories(primary);
            return primary;
        } catch (IOException e) {
            // Fallback: user home (for sandboxed / read-only tmpdirs)
            String home = System.getProperty("user.home");
            return Paths.get(home, ".thingai", "native-cache", triplet, digest.substring(0, 12));
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        byte[] tmp = new byte[8192];
        int n;
        while ((n = in.read(tmp)) != -1) {
            buf.write(tmp, 0, n);
        }
        return buf.toByteArray();
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(bytes);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
