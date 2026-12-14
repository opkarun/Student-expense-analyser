package com.studentexpensetracker;

import java.io.IOException;
import java.io.PrintStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** JDBC-backed transaction storage. The database driver is supplied at runtime. */
public final class JdbcExpenseRepository implements ExpenseRepository {
    private static final String SELECT_ALL =
            "SELECT id,title,amount,category,expense_date,type FROM expenses ORDER BY id";
    private static final String INSERT =
            "INSERT INTO expenses(id,title,amount,category,expense_date,type) VALUES(?,?,?,?,?,?)";
    private static final String UPDATE =
            "UPDATE expenses SET title=?,amount=?,category=?,expense_date=?,type=? WHERE id=?";
    private static final String DELETE_BY_ID = "DELETE FROM expenses WHERE id=?";

    private final Connection connection;

    public JdbcExpenseRepository(String url, String user, String password) throws SQLException {
        if (url == null || url.trim().isEmpty()) {
            throw new IllegalArgumentException("A JDBC URL is required.");
        }
        if (user == null || user.trim().isEmpty()) {
            connection = DriverManager.getConnection(url);
        } else {
            connection = DriverManager.getConnection(url, user, password == null ? "" : password);
        }
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS expenses ("
                    + "id BIGINT PRIMARY KEY, "
                    + "title VARCHAR(200) NOT NULL, "
                    + "amount DECIMAL(12,2) NOT NULL, "
                    + "category VARCHAR(80) NOT NULL, "
                    + "expense_date VARCHAR(10) NOT NULL, "
                    + "type VARCHAR(30) NOT NULL)");
        } catch (SQLException e) {
            try {
                connection.close();
            } catch (SQLException closeError) {
                e.addSuppressed(closeError);
            }
            throw e;
        }
    }

    @Override
    public List<Expense> load() throws IOException {
        List<Expense> expenses = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(SELECT_ALL)) {
            while (rows.next()) {
                long id = rows.getLong("id");
                String title = rows.getString("title");
                double amount = rows.getDouble("amount");
                String category = rows.getString("category");
                String date = rows.getString("expense_date");
                String type = rows.getString("type");
                if ("Income".equalsIgnoreCase(type)) {
                    expenses.add(new IncomeExpense(id, title, amount, category, date));
                } else {
                    expenses.add(new PersonalExpense(id, title, amount, category, date));
                }
            }
            return expenses;
        } catch (SQLException | RuntimeException e) {
            throw new IOException("JDBC read failed.", e);
        }
    }

    @Override
    public void save(List<Expense> expenses) throws IOException {
        try {
            connection.setAutoCommit(false);
            Set<Long> existingIds = new HashSet<>();
            try (Statement select = connection.createStatement();
                 ResultSet rows = select.executeQuery("SELECT id FROM expenses")) {
                while (rows.next()) existingIds.add(rows.getLong(1));
            }
            Set<Long> desiredIds = new HashSet<>();
            try (PreparedStatement update = connection.prepareStatement(UPDATE);
                 PreparedStatement insert = connection.prepareStatement(INSERT)) {
                for (Expense expense : expenses) {
                    long id = expense.getId();
                    desiredIds.add(id);
                    PreparedStatement statement = existingIds.contains(id) ? update : insert;
                    if (statement == update) {
                        update.setString(1, expense.getTitle());
                        update.setDouble(2, expense.getAmount());
                        update.setString(3, expense.getCategory());
                        update.setString(4, expense.getDate());
                        update.setString(5, expense.getType());
                        update.setLong(6, id);
                        update.addBatch();
                    } else {
                        insert.setLong(1, id);
                        insert.setString(2, expense.getTitle());
                        insert.setDouble(3, expense.getAmount());
                        insert.setString(4, expense.getCategory());
                        insert.setString(5, expense.getDate());
                        insert.setString(6, expense.getType());
                        insert.addBatch();
                    }
                }
                update.executeBatch();
                insert.executeBatch();
            }
            try (PreparedStatement delete = connection.prepareStatement(DELETE_BY_ID)) {
                for (Long existingId : existingIds) {
                    if (!desiredIds.contains(existingId)) {
                        delete.setLong(1, existingId);
                        delete.addBatch();
                    }
                }
                delete.executeBatch();
            }
            connection.commit();
        } catch (SQLException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackError) {
                e.addSuppressed(rollbackError);
            }
            throw new IOException("JDBC write failed: " + e.getMessage(), e);
        } finally {
            try {
                connection.setAutoCommit(true);
            } catch (SQLException ignored) {
                // Preserve the write error, if any; close() will still release the connection.
            }
        }
    }

    /** Executes arbitrary SQL and prints any result sets or update counts. */
    public void executeSql(String sql, PrintStream output) throws IOException {
        if (sql == null || sql.trim().isEmpty()) {
            throw new IOException("SQL statement cannot be empty.");
        }
        try (Statement statement = connection.createStatement()) {
            boolean hasResultSet = statement.execute(sql);
            boolean reportedResult = false;
            while (true) {
                if (hasResultSet) {
                    try (ResultSet resultSet = statement.getResultSet()) {
                        printResultSet(resultSet, output);
                    }
                    reportedResult = true;
                } else {
                    int updateCount = statement.getUpdateCount();
                    if (updateCount == -1) break;
                    output.println("Affected rows: " + updateCount);
                    reportedResult = true;
                }
                hasResultSet = statement.getMoreResults();
            }
            if (!reportedResult) output.println("Statement executed (no result set).");
        } catch (SQLException e) {
            throw new IOException("SQL execution failed: " + e.getMessage(), e);
        }
    }

    private static void printResultSet(ResultSet resultSet, PrintStream output) throws SQLException {
        ResultSetMetaData metadata = resultSet.getMetaData();
        int columnCount = metadata.getColumnCount();
        for (int column = 1; column <= columnCount; column++) {
            if (column > 1) output.print(" | ");
            output.print(cleanCell(metadata.getColumnLabel(column)));
        }
        output.println();

        int rowCount = 0;
        while (resultSet.next()) {
            for (int column = 1; column <= columnCount; column++) {
                if (column > 1) output.print(" | ");
                output.print(cleanCell(resultSet.getString(column)));
            }
            output.println();
            rowCount++;
        }
        output.println("(" + rowCount + " rows)");
    }

    private static String cleanCell(String value) {
        return value == null ? "NULL" : value.replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t");
    }

    @Override
    public void close() throws IOException {
        try {
            connection.close();
        } catch (SQLException e) {
            throw new IOException("JDBC close failed.", e);
        }
    }
}
