# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

JavaFX desktop app ("АвтоПро") for managing a driving school, backed by MySQL. Java 21, Maven, JPMS module `autoschool.autoschool_javafx`. Code comments, DB identifiers and stored values are in Ukrainian.

## Commands

Use the Maven wrapper (`mvnw.cmd` on Windows, `./mvnw` elsewhere):

```
.\mvnw.cmd compile
.\mvnw.cmd clean javafx:run
.\mvnw.cmd test -Dtest=ClassName#method
```

JUnit 5 is declared in `pom.xml`, but there is no `src/test` yet. No Surefire version is pinned, so check that tests are actually discovered when adding the first ones. No linter is configured.

Beyond the main window and login/registration forms, the app needs the MySQL database `автошкола`. It runs in Docker (`compose.yaml`: MySQL 8.4 on `127.0.0.1:3307` with `lower_case_table_names=1`, phpMyAdmin on `:8081`; start with `docker compose up -d`). `DataBase` reads `db.url`/`db.user`/`db.password` from `db.properties` in the working directory (override with `-Ddb.config=<path>`; template `db.properties.example`). `db.properties`, `.env` and `.env.claude` hold passwords and are git-ignored; never print or commit them. Schema and data changes are numbered scripts in `db/` (see `db/README.md`), run in order; the original application tables have no script, so infer them from the SQL in the code.

To query the DB, use the read-only `claude_ro` account, passing input via stdin rather than `-e` (quoting breaks in PowerShell): `docker exec -i --env-file .env.claude autopro-mysql mysql -uclaude_ro --default-character-set=utf8mb4 < query.sql`. Schema changes are prepared as SQL scripts for the user to run as root.

`out/artifacts/` holds committed IntelliJ build output; don't edit it.

## Architecture

**Screens.** Each screen is an FXML file under `src/main/resources/autoschool/autoschool_javafx/` with a controller in the corresponding package (`Admin`, `Instructor`, `Student`, `TestsPDR`, or the root package). There is no service/DAO/model layer: controllers hold UI logic, validation, SQL and the row classes for their tables (nested static classes such as `AdminCourses.FullInfoCourse`, read by `PropertyValueFactory`).

**Navigation** has two levels:
- `MainWindow`, `LoginWindow` and the registration forms replace the whole `Scene` on the stage.
- After login, the role's `*MenuWindow` is the shell. Sub-screens are loaded into its public `contentArea`. The loader must pass context to the controller after `load()`: the `set<Role>MenuWindow(...)` reference (also used to navigate back), `setCurrentLanguage()`, and, where it exists, `setCurrentRoleState(...)`.

`initialize()` runs before these setters, so it cannot use the menu window reference. Screens that need data that early read static state instead.

**Global state is static.** `MainWindow.currentRoleState` is 0 = student, 1 = instructor, 2 = admin, and shared screens (login, settings, tests) switch on it. The logged-in user's id is on the menu window (`StudentMenuWindow.id_student`, `InstructorMenuWindow.id_instructor`). `AdminSplitMembers.selectMember` (1 = instructor, 2 = student) determines which member type `AdminHandleMembers` and `AdminAddMember` work on.

**Database.** Each operation opens its own `DriverManager` connection; there is no pool. `DataBase` holds the account SQL (register, login, edit, delete) and test-result inserts; all other SQL is inline in controllers. Main tables: `студент`, `інструктор`, `адміністратор`, `курси`, `розклад`, `локація`, `практичні_заняття`, `тести_теорія`, `спец_вхід` (special passwords required to register as instructor or admin).
- Identifier casing varies between queries (`Студент`/`студент`, `Id_інструктор`/`id_інструктор`), so the code relies on case-insensitive MySQL table names (the Windows default).
- A student has up to two courses: `id_курси` (main) and `додатковий_курс` (additional). Queries about course membership must consider both.

**Passwords.** Account passwords (`Пароль_входу`) go through `PasswordHasher` (unsalted SHA-256 hex; `jbcrypt` is a dependency but unused). Account deletion compares the hash directly in SQL, so moving to a salted hash requires changing that as well as login. `CommonMethods.encrypt` is a no-op used only by the show-password toggle. The special passwords in `спец_вхід` are stored in plaintext.

## Conventions and pitfalls

- **Localization:** controllers implement `Localisation.translate()` and set each text from `LanguageManager.getString(key)`. Add every new key to both `language_ua.properties` (`\uXXXX` escapes) and `language_en.properties`. The Ukrainian locale code is `ua`, not `uk`. Registered windows are never notified of a language change, so each screen must call `translate()` itself.
- **Stored values are not localized:** statuses, weekdays, sex and test names are saved in Ukrainian regardless of UI language (`CommonMethods.*ComboBoxList`); don't replace them with `LanguageManager` strings. Category A is the Cyrillic letter `А`, while B, C and D are Latin.
- **New packages with FXML controllers** must be both `exports`-ed and `opens`-ed `to javafx.fxml` in `module-info.java`.
- **FXML path casing:** resource directories are `Admin`, `Instructor`, `Student`, but many `getResource` calls use lowercase. This works only from a directory on a case-insensitive filesystem, not from a jar or on Linux. Use the real casing in new code.
- Shared constants and alert dialogs are in `BasicValues`; input filters and combo box contents are in `CommonMethods`. Forms validate in `areAllFieldsFilled()`, marking invalid fields with `BasicValues.HIGHLIGHT_BORDERS`.
- Test screens (`TestsPDR`) have questions hardcoded in FXML, the language files and the controller; answers are checked by comparing localized text.
