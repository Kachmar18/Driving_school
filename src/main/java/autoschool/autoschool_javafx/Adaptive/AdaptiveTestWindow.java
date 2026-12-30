package autoschool.autoschool_javafx.Adaptive;

import autoschool.autoschool_javafx.BasicValues;
import autoschool.autoschool_javafx.LanguageManager;
import autoschool.autoschool_javafx.Localisation;
import autoschool.autoschool_javafx.Student.StudentMenuWindow;
import com.jfoenix.controls.JFXButton;
import com.jfoenix.controls.JFXRadioButton;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.sql.SQLException;

/**
 * Екран діагностичного й адаптивного тестів: одне питання за раз.
 * У базу тест потрапляє лише після «Завершити тестування».
 */
public class AdaptiveTestWindow implements Localisation {
    private static final double IMAGE_MAX_WIDTH = 640;
    private static final double IMAGE_MAX_HEIGHT = 400;

    public Label testTitleLabel, progressLabel, questionLabel;
    public ScrollPane questionScroll;
    public ImageView questionImage;
    public VBox optionsBox;
    public JFXButton interruptButton, previousButton, nextButton, doneTestButton;

    private final AdaptiveTestRepository repository = new AdaptiveTestRepository();
    private StudentMenuWindow studentMenuWindow;
    private AdaptiveTest test;
    private TestSession session;

    public void setStudentMenuWindow(StudentMenuWindow menuWindow) {
        this.studentMenuWindow = menuWindow;
    }

    public void setCurrentLanguage() {
        translate();
    }

    public void translate() {
        interruptButton.setText(LanguageManager.getString("interruptTestButton"));
        previousButton.setText(LanguageManager.getString("previousQuestionButton"));
        nextButton.setText(LanguageManager.getString("nextQuestionButton"));
        doneTestButton.setText(LanguageManager.getString("doneTestButton"));
    }

    /** Генерує тест для студента, який увійшов, і показує перше питання. */
    public void startTest() throws SQLException {
        showTest(repository.createTest(StudentMenuWindow.id_student));
    }

    void showTest(AdaptiveTest newTest) {
        test = newTest;
        session = new TestSession(test, () -> System.nanoTime() / 1_000_000);
        testTitleLabel.setText(title(test));
        showQuestion();
    }

    static String title(AdaptiveTest test) {
        return LanguageManager.getString(test.diagnostic() ? "diagnosticTestLabel" : "adaptiveTestLabel");
    }

    private void showQuestion() {
        QuestionContent question = session.current();
        progressLabel.setText(String.format(LanguageManager.getString("questionProgressLabel"),
                session.index() + 1, session.size()));
        questionLabel.setText(question.text());
        showImage(question.image());
        showOptions(question);

        previousButton.setDisable(session.isFirst());
        nextButton.setVisible(!session.isLast());
        doneTestButton.setVisible(session.isLast());
        questionScroll.setVvalue(0);
    }

    private void showImage(byte[] data) {
        boolean hasImage = data != null;
        questionImage.setVisible(hasImage);
        questionImage.setManaged(hasImage); // Без зображення варіанти займають усю ширину
        if (hasImage) {
            Image image = new Image(new ByteArrayInputStream(data));
            questionImage.setImage(image);
            // Малі знаки не розтягуємо
            questionImage.setFitWidth(Math.min(image.getWidth(), IMAGE_MAX_WIDTH));
            questionImage.setFitHeight(Math.min(image.getHeight(), IMAGE_MAX_HEIGHT));
        } else {
            questionImage.setImage(null);
        }
    }

    private void showOptions(QuestionContent question) {
        ToggleGroup group = new ToggleGroup();
        optionsBox.getChildren().clear();
        for (QuestionContent.Option option : question.options()) {
            JFXRadioButton button = new JFXRadioButton(option.text());
            button.setUnSelectedColor(Color.web("#01141D"));
            button.setTextFill(Color.web("#01141D"));
            button.setWrapText(true);
            button.setMaxWidth(Double.MAX_VALUE);
            button.setUserData(option.id());
            button.setToggleGroup(group);
            button.setSelected(Integer.valueOf(option.id()).equals(session.selectedOption()));
            optionsBox.getChildren().add(button);
        }
        // Слухач групи, а не onAction: вибір стрілками з клавіатури onAction не викликає
        group.selectedToggleProperty().addListener((observable, previous, selected) -> {
            if (selected != null) {
                session.select((Integer) selected.getUserData());
            }
        });
    }

    public void previousButton() {
        session.goTo(session.index() - 1);
        showQuestion();
    }

    public void nextButton() {
        session.goTo(session.index() + 1);
        showQuestion();
    }

    public void interruptButton() throws IOException {
        session.pause();
        if (BasicValues.showConfirmationDialog(LanguageManager.getString("interruptTestConfirm"))) {
            studentMenuWindow.handleTests();
        } else {
            session.resume();
        }
    }

    public void doneTestButton() throws IOException {
        // ! Вимикаємо одразу: друге збереження записало б тест і змінило профіль ще раз
        doneTestButton.setDisable(true);
        session.pause();

        if (session.unansweredCount() > 0 && !BasicValues.showConfirmationDialog(String.format(
                LanguageManager.getString("unansweredTestConfirm"), session.unansweredCount()))) {
            session.goTo(session.firstUnanswered());
            showQuestion();
            doneTestButton.setDisable(false);
            return;
        }

        TestResult result;
        try {
            result = repository.save(test, session.answers());
        } catch (SQLException e) {
            // Транзакцію відкочено, тому можна безпечно спробувати ще раз
            e.printStackTrace();
            BasicValues.showErrorAlert(LanguageManager.getString("saveTestError"));
            session.resume();
            doneTestButton.setDisable(false);
            return;
        }
        showResult(result);
    }

    private void showResult(TestResult result) throws IOException {
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/autoschool/autoschool_javafx/TestsPDR/test-adaptive-result.fxml"));
        Parent fxml = loader.load();

        AdaptiveResultWindow resultWindow = loader.getController();
        resultWindow.setStudentMenuWindow(studentMenuWindow);
        resultWindow.setCurrentLanguage();
        resultWindow.showResult(title(test), result);

        studentMenuWindow.contentArea.getChildren().setAll(fxml);
    }
}
