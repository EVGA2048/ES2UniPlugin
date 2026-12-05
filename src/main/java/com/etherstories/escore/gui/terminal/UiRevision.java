package com.etherstories.escore.gui.terminal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.Properties;

/** Persistent definition publication sequence, independent of transport integrity. */
final class UiRevision {
    private final Path file;

    UiRevision(Path file) { this.file = file; }

    record Publication(String sequence, LocalDate date) {}

    synchronized Publication publish(String hash, LocalDate date) throws IOException {
        if (!hash.matches("[0-9a-f]{16}")) throw new IOException("Invalid definition hash");
        long count = 0;
        if (Files.exists(file)) {
            Properties previous = new Properties();
            try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                previous.load(reader);
                count = Long.parseLong(previous.getProperty("count", ""));
                LocalDate previousDate = LocalDate.parse(previous.getProperty("date", ""));
                String previousHash = previous.getProperty("hash", "");
                if (count < 1 || !previousHash.matches("[0-9a-f]{16}"))
                    throw new IllegalArgumentException("Invalid revision record");
                if (hash.equals(previousHash)) return new Publication(Long.toString(count), previousDate);
            } catch (RuntimeException ex) {
                throw new IOException("Invalid UI revision record: " + file.getFileName(), ex);
            }
        }
        if (count == Long.MAX_VALUE) throw new IOException("UI revision sequence exhausted");
        long next = count + 1;
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, "hash=" + hash + "\ndate=" + date + "\ncount=" + next + "\n", StandardCharsets.UTF_8);
        try {
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
        return new Publication(Long.toString(next), date);
    }

}
