package ai.kompile.kronicle.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lightweight opt-in live folder watcher for connected Obsidian vaults and Markdown directories.
 * Persists watched roots in {@code <workspace>/config/watch-folders.json} and idempotently
 * upserts created/modified {@code .md} files into {@link PersonalBrainService}.
 */
public final class VaultWatchService implements AutoCloseable {
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final long DEBOUNCE_MS = 400L;

    private final PersonalBrainService brain;
    private final Path configFile;
    private final WatchService watchService;
    private final Map<WatchKey, WatchedRoot> keys = new ConcurrentHashMap<>();
    private final Map<Path, Long> lastProcessedMs = new ConcurrentHashMap<>();
    private final Set<Path> registeredRoots = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread worker;

    private record WatchedRoot(Path vaultRoot, Path directory) { }

    public VaultWatchService(PersonalBrainService brain) throws IOException {
        this.brain = brain;
        this.configFile = brain.workspaceRoot().resolve("config").resolve("watch-folders.json");
        this.watchService = FileSystems.getDefault().newWatchService();
    }

    public void start() throws IOException {
        if (!running.compareAndSet(false, true)) return;
        for (Path root : loadConfiguredRoots()) {
            if (Files.isDirectory(root)) {
                registerTree(root, root);
            }
        }
        worker = new Thread(this::watchLoop, "kronicle-vault-watcher");
        worker.setDaemon(true);
        worker.start();
    }

    public List<String> addWatchedFolder(Path folder) throws IOException {
        if (folder == null || !Files.isDirectory(folder)) {
            throw new IllegalArgumentException("Watch folder does not exist: " + folder);
        }
        Path norm = folder.toAbsolutePath().normalize();
        Set<Path> roots = new LinkedHashSet<>(loadConfiguredRoots());
        roots.add(norm);
        saveConfiguredRoots(roots);
        if (running.get()) {
            registerTree(norm, norm);
        }
        return roots.stream().map(Path::toString).toList();
    }

    public List<String> listWatchedFolders() throws IOException {
        return loadConfiguredRoots().stream().map(Path::toString).toList();
    }

    private void registerTree(Path vaultRoot, Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return;
        if (isIgnored(dir)) return;
        try (var walk = Files.walk(dir, 6)) {
            walk.filter(Files::isDirectory)
                    .filter(p -> !isIgnored(p))
                    .forEach(sub -> {
                        try {
                            Path normSub = sub.toAbsolutePath().normalize();
                            if (registeredRoots.add(normSub)) {
                                WatchKey key = normSub.register(
                                        watchService,
                                        StandardWatchEventKinds.ENTRY_CREATE,
                                        StandardWatchEventKinds.ENTRY_MODIFY);
                                keys.put(key, new WatchedRoot(vaultRoot, normSub));
                            }
                        } catch (IOException ignored) {
                            // Ignore transient permission or race issues on nested subdirectories.
                        }
                    });
        }
    }

    private void watchLoop() {
        while (running.get()) {
            WatchKey key;
            try {
                key = watchService.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ClosedWatchServiceException e) {
                break;
            }
            WatchedRoot watched = keys.get(key);
            if (watched == null) {
                key.reset();
                continue;
            }
            for (WatchEvent<?> event : key.pollEvents()) {
                if (event.kind() == StandardWatchEventKinds.OVERFLOW) continue;
                @SuppressWarnings("unchecked")
                Path relative = ((WatchEvent<Path>) event).context();
                if (relative == null) continue;
                Path full = watched.directory().resolve(relative).toAbsolutePath().normalize();
                if (isIgnored(full)) continue;
                try {
                    if (Files.isDirectory(full)) {
                        registerTree(watched.vaultRoot(), full);
                    } else if (Files.isRegularFile(full)
                            && full.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".md")) {
                        long now = System.currentTimeMillis();
                        Long prev = lastProcessedMs.put(full, now);
                        if (prev != null && (now - prev) < DEBOUNCE_MS) {
                            continue;
                        }
                        ObsidianBrainBridge.upsertSingleMarkdownFile(brain, watched.vaultRoot(), full);
                    }
                } catch (Exception ignored) {
                    // Never crash background watcher on transient editor save-lock races.
                }
            }
            if (!key.reset()) {
                keys.remove(key);
            }
        }
    }

    private static boolean isIgnored(Path path) {
        String s = path.toString().replace('\\', '/');
        return s.contains("/.obsidian/") || s.endsWith("/.obsidian")
                || s.contains("/.git/") || s.endsWith("/.git")
                || s.contains("/.trash/") || s.endsWith("/.trash");
    }

    @SuppressWarnings("unchecked")
    private List<Path> loadConfiguredRoots() throws IOException {
        if (!Files.isRegularFile(configFile)) return List.of();
        Map<String, Object> raw = MAPPER.readValue(configFile.toFile(), Map.class);
        Object folders = raw.get("folders");
        if (!(folders instanceof List<?> list)) return List.of();
        List<Path> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof String s && !s.isBlank()) {
                out.add(Path.of(s.trim()).toAbsolutePath().normalize());
            }
        }
        return out;
    }

    private void saveConfiguredRoots(Collection<Path> roots) throws IOException {
        Files.createDirectories(configFile.getParent());
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("schemaVersion", "kronicle.watch-folders.v1");
        envelope.put("updatedAt", Instant.now().toString());
        envelope.put("folders", roots.stream().map(Path::toString).toList());
        Path tmp = configFile.resolveSibling(configFile.getFileName() + ".tmp");
        Files.writeString(tmp, MAPPER.writeValueAsString(envelope) + "\n", StandardCharsets.UTF_8);
        Files.move(tmp, configFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    @Override
    public void close() throws IOException {
        running.set(false);
        watchService.close();
        if (worker != null) {
            worker.interrupt();
        }
    }
}
