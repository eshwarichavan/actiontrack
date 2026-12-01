package com.actiontrack.store;

import com.actiontrack.error.ActionTrackException;
import com.actiontrack.model.StoreData;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** JSON store: load, deterministic serialisation, atomic save (spec §10, NFR-04, NFR-05). */
public final class JsonStore {
    public static final ObjectMapper MAPPER = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private static final ObjectWriter WRITER;

    static {
        DefaultIndenter indenter = new DefaultIndenter("  ", "\n");
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
        printer.indentObjectsWith(indenter);
        printer.indentArraysWith(indenter);
        WRITER = MAPPER.writer(printer);
    }

    private final Path path;

    public JsonStore(Path path) {
        this.path = path;
    }

    public Path path() { return path; }

    /** Missing file gives an empty store. A corrupt file raises and is never touched (TC-U-84, TC-U-85). */
    public StoreData load() {
        if (!Files.exists(path)) {
            return new StoreData();
        }
        StoreData data;
        try {
            data = MAPPER.readValue(Files.readString(path, StandardCharsets.UTF_8), StoreData.class);
        } catch (IOException e) {
            throw ActionTrackException.storeCorrupt("store is corrupt: " + path + " (" + firstLine(e.getMessage())
                    + "). Fix or delete it.");
        }
        if (data == null || data.schemaVersion != StoreData.SCHEMA_VERSION) {
            throw ActionTrackException.storeCorrupt("store is corrupt: " + path + " (unsupported schema_version). Fix or delete it.");
        }
        return data;
    }

    /** Serialise, write to a temp file, then atomically replace (NFR-04). */
    public void save(StoreData data) {
        try {
            Path dir = path.toAbsolutePath().getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            byte[] json = toJson(data).getBytes(StandardCharsets.UTF_8);
            Path tmp = Files.createTempFile(dir == null ? Path.of(".") : dir, path.getFileName().toString(), ".tmp");
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ch.write(ByteBuffer.wrap(json));
                ch.force(true); // review M-3 / spec section 10: flush to disk before the atomic replace
            }
            try {
                Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw ActionTrackException.runtime("IO_ERROR", "cannot write store " + path + ": " + e.getMessage());
        }
    }

    public static String toJson(Object value) {
        try {
            return WRITER.writeValueAsString(value) + "\n";
        } catch (IOException e) {
            throw ActionTrackException.runtime("IO_ERROR", "cannot serialise: " + e.getMessage());
        }
    }

    private static String firstLine(String s) {
        if (s == null) {
            return "unreadable";
        }
        int nl = s.indexOf('\n');
        return nl < 0 ? s : s.substring(0, nl);
    }
}
