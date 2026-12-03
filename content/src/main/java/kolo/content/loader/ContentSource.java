package kolo.content.loader;

import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/** Звідки читати файли контенту. */
@FunctionalInterface
public interface ContentSource {

    /**
     * @param fileName ім'я файлу, напр. {@code ideologies.yaml} або {@code events/internal/strike.yaml}
     * @return вміст файлу або {@link Optional#empty()}, якщо файлу немає
     */
    Optional<byte[]> read(String fileName) throws IOException;

    /**
     * Відсортований список відносних шляхів (через {@code /}) усіх {@code *.yaml} у підкаталозі контенту
     * (напр. {@code events} або {@code templates/countries}).
     *
     * <p>За замовчуванням порожній: прості тестові джерела без подій і шаблонів можуть не перевизначати цей метод.
     */
    default List<String> list(String directory) throws IOException {
        return List.of();
    }

    /** Контент, вбудований у гру: ресурси класпасу {@code /content/}. */
    static ContentSource bundled() {
        return new ContentSource() {
            @Override
            public Optional<byte[]> read(String fileName) throws IOException {
                try (InputStream in = ContentSource.class.getResourceAsStream("/content/" + fileName)) {
                    return in == null ? Optional.empty() : Optional.of(in.readAllBytes());
                }
            }

            @Override
            public List<String> list(String directory) throws IOException {
                String cleanDir = cleanDirectory(directory);
                String resourceRoot = "content/" + cleanDir;
                TreeSet<String> found = new TreeSet<>();
                Enumeration<URL> urls = ContentSource.class.getClassLoader().getResources(resourceRoot);
                while (urls.hasMoreElements()) {
                    URL url = urls.nextElement();
                    String protocol = url.getProtocol();
                    if ("file".equals(protocol)) {
                        Path root = toPath(url);
                        collectYamlFromDirectory(root, cleanDir, found);
                    } else if ("jar".equals(protocol)) {
                        JarURLConnection conn = (JarURLConnection) url.openConnection();
                        String prefix = resourceRoot + "/";
                        try (JarFile jar =
                                new JarFile(toPath(conn.getJarFileURL()).toFile())) {
                            Enumeration<JarEntry> entries = jar.entries();
                            while (entries.hasMoreElements()) {
                                JarEntry entry = entries.nextElement();
                                String name = entry.getName();
                                if (!entry.isDirectory() && name.startsWith(prefix) && name.endsWith(".yaml")) {
                                    found.add(name.substring("content/".length()));
                                }
                            }
                        }
                    }
                }
                return List.copyOf(found);
            }
        };
    }

    /** Контент з каталогу на диску (моди, інструменти балансу). */
    static ContentSource directory(Path dir) {
        Objects.requireNonNull(dir, "dir");
        return new ContentSource() {
            @Override
            public Optional<byte[]> read(String fileName) throws IOException {
                Path file = dir.resolve(fileName);
                return Files.isRegularFile(file) ? Optional.of(Files.readAllBytes(file)) : Optional.empty();
            }

            @Override
            public List<String> list(String directory) throws IOException {
                String cleanDir = cleanDirectory(directory);
                Path sub = dir.resolve(cleanDir);
                if (!Files.isDirectory(sub)) {
                    return List.of();
                }
                TreeSet<String> found = new TreeSet<>();
                collectYamlFromDirectory(sub, cleanDir, found);
                return List.copyOf(found);
            }
        };
    }

    private static String cleanDirectory(String directory) {
        Objects.requireNonNull(directory, "directory");
        String clean = directory.replace('\\', '/');
        while (clean.startsWith("/")) {
            clean = clean.substring(1);
        }
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        return clean;
    }

    private static Path toPath(URL url) throws IOException {
        try {
            return Path.of(url.toURI());
        } catch (URISyntaxException e) {
            throw new IOException("Invalid resource URI: " + url, e);
        }
    }

    private static void collectYamlFromDirectory(Path root, String prefix, TreeSet<String> out) throws IOException {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(root)) {
            stream.filter(Files::isRegularFile).forEach(file -> {
                String name = file.getFileName().toString();
                if (name.endsWith(".yaml")) {
                    String relative = root.relativize(file).toString().replace('\\', '/');
                    out.add(prefix.isEmpty() ? relative : prefix + "/" + relative);
                }
            });
        }
    }
}
