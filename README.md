# Campus Cash

Campus Cash is a student-focused expense tracker. It has a React web interface and a Java backend, plus a separate Java console interface. Both interfaces use the same transaction service and expense storage. The web app also supports a student profile, category budgets, and savings goals.
hi

## What the application does

- Record income and expenses with a title, amount, category, and date.
- Edit, delete, search, sort, filter, and summarize transactions.
- View dashboard totals, category spending, budgets, reports, and savings-goal progress.
- Import transactions from CSV into the configured JDBC database and export JDBC transactions to CSV from the console.
- Store transactions in MySQL through JDBC. CSV files are used only to transfer transaction data.
- Store the web app's profile, budgets, and goals in a separate local settings file.

## How the pieces fit together

```mermaid
flowchart LR
    subgraph Browser[React web app]
        UI[App and page components]
        State[React state and derived views]
        UI --> State
    end

    subgraph Java[Java application]
        API[ApiServer<br/>HTTP and JSON]
        Service[ExpenseService<br/>validation, IDs, reports]
        Domain[Expense / PersonalExpense / IncomeExpense]
        Repository[ExpenseRepository]
        JDBC[JdbcExpenseRepository]
        CSV[CSV import/export]
        Settings[TrackerSettingsStore<br/>profile, budgets, goals]
        Goal[SavingsGoal]
        API --> Service
        Service --> Domain
        Service --> Repository
        Repository --> JDBC
        API --> Settings
        Settings --> Goal
    end

    Browser -->|HTTP JSON at 127.0.0.1:8080| API
    Main --> CSV
    Settings --> SettingsFile[(data/tracker-settings.bin)]
    JDBC --> Database[(MySQL expenses table)]

    Console[Main<br/>Java console] --> Service
```

### Web request and data flow

 `ExpenseService` applies the transaction rules, assigns an ID, updates its in-memory list, and asks the selected repository to save. `TrackerSettingsStore` updates and saves profile, budget, and goal data separately.
 The API returns JSON. The frontend refreshes its state and React renders the updated totals, tables, charts, or progress indicators.

The console application starts at `Main` and calls `ExpenseService` directly. It uses the same expense repository and transaction rules as the web API, but it does not use the React interface or the profile, budget, and goal API.

## Source layout

```text
campuscash/
├── src/main/java/com/studentexpensetracker/  Java backend and console
├── data/                                     Local CSV and settings files
├── CampusCash_Presentation.html              Standalone presentation artifact
└── README.md
```

`out/`,  are generated or installed files, not the main source. The repository has no Maven or Gradle build file; Java is compiled directly with the JDK.

## Java components

All Java source files are in the `com.studentexpensetracker` package.

### Entry points and application logic

| File | Responsibility and connections |
| --- | --- |
| `Main.java` | Console entry point. Requires JDBC storage, creates `ExpenseService`, and runs the menu for add/list/search/edit/delete, summaries, sorting, CSV import/export, and demos. |
| `ApiServer.java` | Web entry point. Starts an HTTP server on `127.0.0.1:8080`, registers the `/api` routes, converts request data to service calls, and serializes responses. It shares `ExpenseService` for transaction work and uses `TrackerSettingsStore` for profile, budgets, and goals. |
| `ExpenseService.java` | Core transaction service. Loads records at startup, keeps the active list in memory, assigns increasing IDs, creates the right transaction subtype, performs CRUD/search/summary operations, and saves after changes. Its public methods are synchronized because the HTTP server can handle requests on worker threads. |
| `ExpenseRepository.java` | JDBC storage contract used by `ExpenseService`: `load`, `save`, and optional `close`. |
| `ExpenseNotFoundException.java` | Checked exception used when a requested transaction ID does not exist. The API translates it to a not-found response. |

### Transaction model and shared helpers

| File | Responsibility and connections |
| --- | --- |
| `Expense.java` | Abstract base model for a transaction. Stores ID, title, amount, category, and date; validates fields; implements date-and-ID ordering with `Comparable`; and provides console display formatting. |
| `PersonalExpense.java` | Concrete subtype for an expense. Its backend type name is `Personal`; the web UI displays any non-`Income` type as “Expense.” |
| `IncomeExpense.java` | Concrete subtype for income. Income is stored in the same list and repository as expenses, but totals and reports distinguish it by type. |
| `MoneyTools.java` | Checks positive and non-negative amounts, limits transaction values to 9,000,000,000, rounds to two decimal places, and formats amounts for CSV, JSON, and console output. The implementation uses Java `double` values. |
| `DateTools.java` | Validates `YYYY-MM-DD` dates, produces today's date using India Standard Time, and supplies date/month helpers used by the service and console summaries. |
| `SimpleJson.java` | Small parser for flat JSON objects sent by the frontend. It reads string, numeric, boolean, and null values into a map; it is not a general-purpose JSON library. `ApiServer` builds JSON response strings. |

### Persistence and settings

| File | Responsibility and connections |
| --- | --- |
| `CsvExpenseRepository.java` | CSV transfer helper. Reads and writes `id,title,amount,category,date,type` rows, including quoted commas and line breaks. It is not a transaction store. |
| `JdbcExpenseRepository.java` | The transaction store. Creates an `expenses` table if needed, loads records ordered by ID, and writes the current list inside a database transaction. MySQL Connector/J is in `lib/`. |
| `TrackerSettingsStore.java` | Separate persistence for the web app's profile map, category-budget map, and savings-goal list. It loads and saves Java-serialized data in `data/tracker-settings.bin`; it does not use the expense repository. |
| `SavingsGoal.java` | Serializable goal model used by `TrackerSettingsStore`. Validates the target and saved amount, tracks completion, and accepts contributions. |

### Course demonstration

`JavaConceptWorkshop.java` is an educational console option, not part of the normal web request path. `Main` option 11 passes it the current transactions. It demonstrates strings and arrays, collections and maps, sorting and streams, generics, exception handling, basic test-case examples, threads and synchronization, wait/notify, and file/object-stream operations. The file examples may create files under `data/course-demo/`.




## Local data and storage selection

- Transactions are stored in MySQL. The console requires `EXPENSE_JDBC_URL` and will not start with a CSV fallback.
- `data/tracker-settings.bin` stores the profile, budgets, and goals through Java object serialization. The frontend's “Export settings” action downloads a separate JSON snapshot; it does not change the backend's `.bin` storage format.
- `EXPENSE_JDBC_URL` is required by `Main`; `EXPENSE_JDBC_USER` and `EXPENSE_JDBC_PASSWORD` provide optional credentials. The profile, budgets, and goals remain in the local settings file.
- MySQL Connector/J 26.10.0 is in `lib/mysql-connector-j-26.10.0.jar`. Include it on the runtime classpath with `java -cp ".\out;.\lib\*" com.studentexpensetracker.Main` from the repository root. For another database, supply that database's driver separately. Use menu option 9 to import CSV rows into JDBC and option 8 to export the current JDBC rows to CSV.
- For MySQL, create the database first, add MySQL Connector/J's JAR to `lib`, and set `EXPENSE_JDBC_URL` to `jdbc:mysql://localhost:3306/campuscash` along with `EXPENSE_JDBC_USER` and `EXPENSE_JDBC_PASSWORD`. Menu option 12 accepts SQL statements and uses JDBC `Statement.execute()` so it can display result sets or affected-row counts. After a statement, the app reloads transactions from the `expenses` table.
- You can put those three settings in a `.env` file in the repository root; copy `.env.example` and change the username/password. The app reads `.env` at startup, with process environment variables taking precedence. `.env` is ignored by Git so local credentials are not added to commits.
- Data paths are relative to the process's current working directory. Start the Java process from this repository's root so it uses this repository's `data/` directory.

The default category names shown by the UI are Food, Transport, Books, Housing, Shopping, and Other. Transaction records themselves can contain other category names; the service does not enforce this fixed list.

## Run locally on Windows

You need a JDK with `javac` and `java`, plus Node.js and npm. Open a PowerShell terminal in the repository root (`campuscash`). Start the Java API in one terminal:

```powershell
$sources = Get-ChildItem .\src\main\java -Recurse -Filter *.java | ForEach-Object { $_.FullName }
New-Item -ItemType Directory -Force .\out | Out-Null
javac -d .\out $sources
java -cp .\out com.studentexpensetracker.ApiServer
```

The API should report that it is listening at `http://127.0.0.1:8080`. Keep this process running. In a second terminal, start the React development server:

```powershell
Set-Location .\frontend
npm ci
npm run dev
```

Open the Vite URL shown in the terminal, normally `http://localhost:5173`. On first launch, the app presents onboarding; you can complete it or skip it. Settings are saved under `data/`; transactions use the configured JDBC database.

To use the console interface instead, stop the API process and run this from the repository root after compiling:

```powershell
java -cp ".\out;.\lib\*" com.studentexpensetracker.Main
```

The console and API are alternative entry points. Run only one process at a time against the same expense store: each process keeps its own in-memory transaction list and saves the full list.

The frontend's connection error mentions .\run-api.ps1, but that script is not present in this repository; use the compile and start commands above.
