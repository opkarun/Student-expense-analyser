package com.studentexpensetracker;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PushbackReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Reads and writes CSV files used to transfer transactions to and from JDBC. */
//hi
public final class CsvExpenseRepository {
    private final Path file;

    public CsvExpenseRepository(String fileName) { file = Paths.get(fileName); }

    public List<Expense> load() throws IOException {
        List<Expense> expenses = new ArrayList<>();
        if (!Files.exists(file)) throw new IOException("CSV file not found: " + file);
        try (PushbackReader reader = new PushbackReader(new BufferedReader(
                new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8)), 1)) {
            List<String> row;
            do {
                row = readCsvRow(reader);
            } while (row != null && isBlank(row));
            if (row == null) return expenses;

            if (!row.isEmpty() && row.get(0).startsWith("\uFEFF")) {
                row.set(0, row.get(0).substring(1));
            }
            Map<String, Integer> header = headerColumns(row);
            boolean hasHeader = header != null;
            if (!hasHeader) header = headerlessColumns(row);
            int recordNumber = 1;
            if (!hasHeader) {
                expenses.add(readExpense(row, header, recordNumber));
            }
            while ((row = readCsvRow(reader)) != null) {
                recordNumber++;
                if (isBlank(row)) continue;
                expenses.add(readExpense(row, header, recordNumber));
            }
        }
        return expenses;
    }

    private Expense readExpense(List<String> columns, Map<String, Integer> header, int recordNumber) throws IOException {
        try {
            String title = value(columns, header, "title", 1, true);
            double amount = Double.parseDouble(value(columns, header, "amount", 2, true).trim());
            String category = value(columns, header, "category", 3, true);
            String date = value(columns, header, "date", 4, true).trim();
            String type = value(columns, header, "type", 5, false);
            if ("Income".equalsIgnoreCase(type.trim())) return new IncomeExpense(recordNumber, title, amount, category, date);
            return new PersonalExpense(recordNumber, title, amount, category, date);
        } catch (RuntimeException e) {
            throw new IOException("Could not read CSV record " + recordNumber + ": " + e.getMessage(), e);
        }
    }

    private static String value(List<String> columns, Map<String, Integer> header, String name,
                                int defaultIndex, boolean required) throws IOException {
        int index = header == null ? defaultIndex : header.containsKey(name) ? header.get(name) : -1;
        if (index < 0) {
            if (required) throw new IOException("CSV header is missing required column '" + name + "'.");
            return "";
        }
        if (index >= columns.size()) {
            if (required) throw new IOException("CSV record is missing column '" + name + "'.");
            return "";
        }
        return columns.get(index);
    }

    private static Map<String, Integer> headerColumns(List<String> row) {
        Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < row.size(); i++) columns.put(row.get(i).trim().toLowerCase(Locale.ROOT), i);
        return columns.containsKey("title") && columns.containsKey("amount")
                && columns.containsKey("category") && columns.containsKey("date") ? columns : null;
    }

    private static Map<String, Integer> headerlessColumns(List<String> firstRow) {
        if (firstRow.size() < 4) return null;
        try {
            Double.parseDouble(firstRow.get(1).trim());
            if (!DateTools.isValid(firstRow.get(3).trim())) return null;
            Map<String, Integer> columns = new HashMap<>();
            columns.put("title", 0);
            columns.put("amount", 1);
            columns.put("category", 2);
            columns.put("date", 3);
            if (firstRow.size() > 4) columns.put("type", 4);
            return columns;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean isBlank(List<String> row) {
        for (String value : row) if (!value.trim().isEmpty()) return false;
        return true;
    }

    public void save(List<Expense> expenses) throws IOException {
        createParentFolder();
        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                Files.newOutputStream(file), StandardCharsets.UTF_8))) {
            writer.write("id,title,amount,category,date,type");
            writer.newLine();
            for (Expense expense : expenses) writeExpense(writer, expense);
        }
    }

    private void createParentFolder() throws IOException {
        Path parent = file.getParent();
        if (parent != null) Files.createDirectories(parent);
    }

    private void writeExpense(BufferedWriter writer, Expense expense) throws IOException {
        writer.write(expense.getId() + "," + quote(expense.getTitle()) + "," + MoneyTools.format(expense.getAmount()) + ","
                + quote(expense.getCategory()) + "," + quote(expense.getDate()) + "," + quote(expense.getType()));
        writer.newLine();
    }

    private static String quote(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    /** Reads one RFC 4180 style CSV record, including quoted commas and newlines. */
    private static List<String> readCsvRow(PushbackReader reader) throws IOException {
        List<String> columns = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        boolean insideQuotes = false;
        boolean recordStarted = false;
        int next;
        while ((next = reader.read()) != -1) {
            char current = (char) next;
            recordStarted = true;
            if (current == '"') {
                if (insideQuotes) {
                    int following = reader.read();
                    if (following == '"') value.append('"');
                    else {
                        insideQuotes = false;
                        if (following != -1) reader.unread(following);
                    }
                } else {
                    insideQuotes = true;
                }
            } else if (current == ',' && !insideQuotes) {
                columns.add(value.toString());
                value.setLength(0);
            } else if ((current == '\n' || current == '\r') && !insideQuotes) {
                if (current == '\r') {
                    int following = reader.read();
                    if (following != '\n' && following != -1) reader.unread(following);
                }
                columns.add(value.toString());
                return columns;
            } else {
                value.append(current);
            }
        }
        if (insideQuotes) throw new IOException("CSV row has an unclosed quote.");
        if (!recordStarted && columns.isEmpty() && value.length() == 0) return null;
        columns.add(value.toString());
        return columns;
    }
}
