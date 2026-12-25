package com.gmart.service;

import com.gmart.web.BusinessException;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Reads the CSV files Excel and Google Sheets save: any of their text encodings, split by comma, semicolon or tab. */
final class CsvReader {

    private CsvReader() {}

    /** One list per spreadsheet row (blank rows included, so row numbers match), values trimmed. */
    static List<List<String>> read(byte[] file) {
        if (file.length >= 4 && file[0] == 'P' && file[1] == 'K' && file[2] == 3 && file[3] == 4
                || file.length >= 4 && (file[0] & 0xFF) == 0xD0 && (file[1] & 0xFF) == 0xCF) {
            throw new BusinessException("This is an Excel file. In Excel, choose File, Save As, \"CSV UTF-8\", and upload that file.");
        }
        String text = decode(file);
        if (text.indexOf('\0') >= 0) {
            throw new BusinessException("This doesn't look like a CSV file");
        }
        return split(text, delimiter(text));
    }

    private static String decode(byte[] b) {
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE) {
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE);
        }
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) {
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString();
        } catch (CharacterCodingException e) {
            text = new String(b, Charset.forName("windows-1252")); // Excel's plain "CSV"
        }
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    /** Excel uses a semicolon in some countries, so take the one the first row uses most. */
    private static char delimiter(String text) {
        String first = text.lines().filter(l -> !l.isBlank()).findFirst().orElse("");
        char best = ',';
        for (char c : new char[]{';', '\t'}) {
            if (count(first, c) > count(first, best)) best = c;
        }
        return best;
    }

    private static long count(String s, char c) {
        return s.chars().filter(x -> x == c).count();
    }

    private static List<List<String>> split(String text, char delimiter) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        boolean quoted = false;
        int quoteRow = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c != '"') {
                    value.append(c);
                } else if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    value.append('"');
                    i++;
                } else {
                    quoted = false;
                }
            } else if (c == '"' && value.toString().isBlank()) {
                value.setLength(0);
                quoted = true;
                quoteRow = rows.size() + 1;
            } else if (c == delimiter) {
                row.add(value.toString().trim());
                value.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(value.toString().trim());
                value.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                value.append(c);
            }
        }
        if (quoted) {
            throw new BusinessException("Row " + quoteRow + " has a quote mark (\") that is never closed");
        }
        if (value.length() > 0 || !row.isEmpty()) {
            row.add(value.toString().trim());
            rows.add(row);
        }
        return rows;
    }
}
