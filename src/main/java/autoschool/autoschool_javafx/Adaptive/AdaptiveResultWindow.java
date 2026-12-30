package autoschool.autoschool_javafx.Adaptive;

import autoschool.autoschool_javafx.Adaptive.KnowledgeProfile.Reason;
import autoschool.autoschool_javafx.Adaptive.TestResult.TopicResult;
import autoschool.autoschool_javafx.LanguageManager;
import autoschool.autoschool_javafx.Localisation;
import autoschool.autoschool_javafx.Student.StudentMenuWindow;
import com.jfoenix.controls.JFXButton;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.PropertyValueFactory;

import java.io.IOException;
import java.util.stream.Collectors;

/** Результат діагностичного або адаптивного тесту: бал, рівень тем і чому їх варто повторити. */
public class AdaptiveResultWindow implements Localisation {
    public Label testTitleLabel, scoreLabel;
    public TableView<TopicRow> topicsTableView;
    public TableColumn<TopicRow, String> topicColumn, correctColumn, levelColumn, adviceColumn;
    public JFXButton returnButton;

    private StudentMenuWindow studentMenuWindow;

    public void initialize() {
        topicColumn.setCellValueFactory(new PropertyValueFactory<>("topic"));
        correctColumn.setCellValueFactory(new PropertyValueFactory<>("correct"));
        levelColumn.setCellValueFactory(new PropertyValueFactory<>("level"));
        adviceColumn.setCellValueFactory(new PropertyValueFactory<>("advice"));
    }

    public void setStudentMenuWindow(StudentMenuWindow menuWindow) {
        this.studentMenuWindow = menuWindow;
    }

    public void setCurrentLanguage() {
        translate();
    }

    public void translate() {
        topicColumn.setText(LanguageManager.getString("resultTopicColumn"));
        correctColumn.setText(LanguageManager.getString("resultCorrectColumn"));
        levelColumn.setText(LanguageManager.getString("resultLevelColumn"));
        adviceColumn.setText(LanguageManager.getString("resultAdviceColumn"));
        returnButton.setText(LanguageManager.getString("returnButton"));
    }

    void showResult(String testTitle, TestResult result) {
        testTitleLabel.setText(testTitle);
        scoreLabel.setText(String.format(LanguageManager.getString("testScoreLabel"),
                result.correctCount(), result.questionCount()));
        topicsTableView.getItems().setAll(result.topics().stream().map(TopicRow::new).toList());
    }

    public void returnButton() throws IOException {
        studentMenuWindow.handleTests();
    }

    /** Рядок таблиці тем. */
    public static class TopicRow {
        private final String topic, correct, level, advice;

        TopicRow(TopicResult result) {
            topic = result.topicName();
            correct = result.correctCount() + " / " + result.askedCount();
            // Округлюємо вниз, щоб 69.99 % слабкої теми не виглядало як 70 %
            level = (int) Math.floor(result.mastery() * 100 + 1e-6) + " %";
            advice = result.reasons().isEmpty() ? "—" : result.reasons().stream()
                    .map(TopicRow::text).collect(Collectors.joining(", "));
        }

        private static String text(Reason reason) {
            return LanguageManager.getString(switch (reason) {
                case LOW_MASTERY -> "reasonLowMastery";
                case REPEATED_ERRORS -> "reasonRepeatedErrors";
                case CRITICAL_ERRORS -> "reasonCriticalErrors";
            });
        }

        public String getTopic() {
            return topic;
        }

        public String getCorrect() {
            return correct;
        }

        public String getLevel() {
            return level;
        }

        public String getAdvice() {
            return advice;
        }
    }
}
