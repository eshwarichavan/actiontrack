package com.actiontrack.parser;

import com.actiontrack.error.ActionTrackException;
import com.actiontrack.error.MalformedNoteException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** File classification and safe text decoding (spec §4.1 steps 1-4, FR-01, FR-09). */
public final class NoteReader {
    public static final long MAX_BYTES = 1_048_576L;

    private NoteReader() { }

    /** Step 1: only .md files (case-insensitive) are notes. */
    public static boolean isMarkdown(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".md");
    }

    /** Steps 2-4: returns LF-normalised text, or throws MalformedNoteException with a fixed reason. */
    public static String readText(Path file) {
        byte[] bytes;
        try {
            if (Files.size(file) > MAX_BYTES) {
                throw new MalformedNoteException(MalformedNoteException.TOO_LARGE, null);
            }
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            throw ActionTrackException.runtime("IO_ERROR", "cannot read " + file + ": " + e.getMessage());
        }
        if (bytes.length == 0) {
            throw new MalformedNoteException(MalformedNoteException.EMPTY, null);
        }
        int scan = Math.min(bytes.length, 8192);
        for (int i = 0; i < scan; i++) {
            if (bytes[i] == 0) {
                throw new MalformedNoteException(MalformedNoteException.BINARY, null);
            }
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new MalformedNoteException(MalformedNoteException.BINARY, null);
        }
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        if (text.isBlank()) {
            throw new MalformedNoteException(MalformedNoteException.EMPTY, null);
        }
        return text;
    }
}
