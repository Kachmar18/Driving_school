-- Адаптивне тестування: банк питань, профіль знань, історія відповідей, рекомендації.
-- Позначення в коментарях (M, d_q, C_q, w1..w4, θ, λ, τ_max, E_min, N, формули (2)-(12))
-- взято зі статті "A Method for Adaptive Test Generation Based on the Knowledge Profile
-- of a Driving School Student".
--
-- Запускати один раз, як root, на базі `автошкола`.
-- DDL у MySQL не відкочується: якщо скрипт зупиниться з помилкою, не запускай його
-- повторно, а спершу подивись, які таблиці вже створено.
--
-- Посилання на контент (тема, питання, варіант, зображення) з історії й профілю
-- мають RESTRICT: питання, на які вже відповідали, не видаляють, а вимикають
-- через `Активне` = 0. Посилання на студента й тест мають CASCADE, як в інших
-- таблицях бази.

SET NAMES utf8mb4;
USE `автошкола`;

-- ======================= Банк питань =======================

CREATE TABLE `тема` (
  `id_тема` int NOT NULL AUTO_INCREMENT,
  `Номер_розділу` smallint unsigned DEFAULT NULL COMMENT 'Номер розділу ПДР, задає порядок показу; NULL для власних тем',
  PRIMARY KEY (`id_тема`),
  KEY `тема_розділ` (`Номер_розділу`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `тема_текст` (
  `id_тема` int NOT NULL,
  `Мова` char(2) NOT NULL COMMENT 'Код мови LanguageManager: ua, en',
  `Назва` varchar(150) NOT NULL,
  PRIMARY KEY (`id_тема`, `Мова`),
  CONSTRAINT `тема_текст_fk0` FOREIGN KEY (`id_тема`) REFERENCES `тема` (`id_тема`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `тема_текст_мова_chk` CHECK (`Мова` IN ('ua', 'en'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `зображення` (
  `id_зображення` int NOT NULL AUTO_INCREMENT,
  `Дані` mediumblob NOT NULL,
  `Тип` varchar(50) NOT NULL COMMENT 'MIME-тип, напр. image/png',
  `Хеш` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'SHA-256 (hex) від Дані: один знак зберігається один раз',
  PRIMARY KEY (`id_зображення`),
  UNIQUE KEY `зображення_хеш_uq` (`Хеш`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `питання` (
  `id_питання` int NOT NULL AUTO_INCREMENT,
  `id_тема` int NOT NULL,
  `Складність` decimal(3,2) NOT NULL DEFAULT 0.50 COMMENT 'd_q з [0,1]',
  `Критичність` decimal(3,2) NOT NULL DEFAULT 0.00 COMMENT 'C_q з [0,1]',
  `Вага` decimal(4,2) NOT NULL DEFAULT 1.00 COMMENT 'v_q у формулі (2)',
  `Обов_язкове` tinyint(1) NOT NULL DEFAULT 0 COMMENT 'Обовʼязкове критичне питання діагностичного тесту',
  `id_зображення` int DEFAULT NULL,
  `Активне` tinyint(1) NOT NULL DEFAULT 1 COMMENT 'Вимкнене питання не потрапляє в нові тести',
  `Дата_створення` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id_питання`),
  KEY `питання_fk0` (`id_тема`),
  KEY `питання_fk1` (`id_зображення`),
  CONSTRAINT `питання_fk0` FOREIGN KEY (`id_тема`) REFERENCES `тема` (`id_тема`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `питання_fk1` FOREIGN KEY (`id_зображення`) REFERENCES `зображення` (`id_зображення`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `питання_складність_chk` CHECK (`Складність` BETWEEN 0 AND 1),
  CONSTRAINT `питання_критичність_chk` CHECK (`Критичність` BETWEEN 0 AND 1),
  CONSTRAINT `питання_вага_chk` CHECK (`Вага` > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `питання_текст` (
  `id_питання` int NOT NULL,
  `Мова` char(2) NOT NULL COMMENT 'Код мови LanguageManager: ua, en',
  `Текст` text NOT NULL,
  `Пояснення` text DEFAULT NULL COMMENT 'Пояснення правильної відповіді',
  PRIMARY KEY (`id_питання`, `Мова`),
  CONSTRAINT `питання_текст_fk0` FOREIGN KEY (`id_питання`) REFERENCES `питання` (`id_питання`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `питання_текст_мова_chk` CHECK (`Мова` IN ('ua', 'en'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `варіант_відповіді` (
  `id_варіанту` int NOT NULL AUTO_INCREMENT,
  `id_питання` int NOT NULL,
  `Правильний` tinyint(1) NOT NULL DEFAULT 0,
  `Порядок` tinyint unsigned NOT NULL COMMENT 'Порядок показу, з 1',
  PRIMARY KEY (`id_варіанту`),
  UNIQUE KEY `варіант_порядок_uq` (`id_питання`, `Порядок`),
  UNIQUE KEY `варіант_питання_uq` (`id_питання`, `id_варіанту`) COMMENT 'Ціль складеного ключа з історії: обраний варіант належить своєму питанню',
  CONSTRAINT `варіант_відповіді_fk0` FOREIGN KEY (`id_питання`) REFERENCES `питання` (`id_питання`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `варіант_текст` (
  `id_варіанту` int NOT NULL,
  `Мова` char(2) NOT NULL COMMENT 'Код мови LanguageManager: ua, en',
  `Текст` text NOT NULL,
  PRIMARY KEY (`id_варіанту`, `Мова`),
  CONSTRAINT `варіант_текст_fk0` FOREIGN KEY (`id_варіанту`) REFERENCES `варіант_відповіді` (`id_варіанту`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `варіант_текст_мова_chk` CHECK (`Мова` IN ('ua', 'en'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- Питання без жодного рядка тут стосується всіх категорій.
CREATE TABLE `питання_категорія` (
  `id_питання` int NOT NULL,
  `Категорія` varchar(2) NOT NULL COMMENT 'Як у курси.Категорія; категорія A кирилична (А)',
  PRIMARY KEY (`id_питання`, `Категорія`),
  KEY `питання_категорія_кат` (`Категорія`),
  CONSTRAINT `питання_категорія_fk0` FOREIGN KEY (`id_питання`) REFERENCES `питання` (`id_питання`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ======================= Профіль знань =======================

-- Відсутність рядків для студента означає першу спробу: генерується діагностичний тест.
CREATE TABLE `рівень_майстерності` (
  `id_студент` int NOT NULL,
  `id_тема` int NOT NULL,
  `Майстерність` decimal(5,4) NOT NULL COMMENT 'M_{s,t} з [0,1], формули (2)-(3)',
  `Повторні_помилки` int unsigned NOT NULL DEFAULT 0 COMMENT 'E_{s,t}, формула (12)',
  `Критичні_помилки` int unsigned NOT NULL DEFAULT 0 COMMENT 'K_{s,t}, формула (12)',
  `Останнє_повторення` datetime DEFAULT NULL COMMENT 'Для давності теми у формулі (7)',
  `Оновлено` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id_студент`, `id_тема`),
  KEY `рівень_майстерності_fk1` (`id_тема`),
  CONSTRAINT `рівень_майстерності_fk0` FOREIGN KEY (`id_студент`) REFERENCES `студент` (`id_студент`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `рівень_майстерності_fk1` FOREIGN KEY (`id_тема`) REFERENCES `тема` (`id_тема`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `рівень_майстерності_chk` CHECK (`Майстерність` BETWEEN 0 AND 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- Кеш над історією_відповідей: оновлюється в тій самій транзакції, що й історія.
CREATE TABLE `стан_питання` (
  `id_студент` int NOT NULL,
  `id_питання` int NOT NULL,
  `Останній_показ` datetime NOT NULL COMMENT 'Для давності питання у формулі (7) і відсіву нещодавніх',
  `Показів` int unsigned NOT NULL DEFAULT 0,
  `Помилок` int unsigned NOT NULL DEFAULT 0,
  `Остання_правильна` tinyint(1) DEFAULT NULL,
  PRIMARY KEY (`id_студент`, `id_питання`),
  KEY `стан_питання_fk1` (`id_питання`),
  CONSTRAINT `стан_питання_fk0` FOREIGN KEY (`id_студент`) REFERENCES `студент` (`id_студент`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `стан_питання_fk1` FOREIGN KEY (`id_питання`) REFERENCES `питання` (`id_питання`) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ======================= Параметри =======================

-- Набори параметрів не переписують, а додають новий і роблять активним.
-- Тест посилається на набір, з яким його згенеровано.
CREATE TABLE `параметри_адаптивності` (
  `id_параметрів` int NOT NULL AUTO_INCREMENT,
  `w1` decimal(4,3) NOT NULL DEFAULT 0.400 COMMENT 'Дефіцит засвоєння теми',
  `w2` decimal(4,3) NOT NULL DEFAULT 0.200 COMMENT 'Відповідність складності',
  `w3` decimal(4,3) NOT NULL DEFAULT 0.200 COMMENT 'Давність повторення',
  `w4` decimal(4,3) NOT NULL DEFAULT 0.200 COMMENT 'Критичність питання',
  `r_w` decimal(4,3) NOT NULL DEFAULT 0.800 COMMENT 'Частка питань зі слабких тем; частка повторення r_r = 1 - r_w',
  `Поріг` decimal(4,3) NOT NULL DEFAULT 0.700 COMMENT 'θ: тема слабка, якщо M < θ',
  `Лямбда` decimal(4,3) NOT NULL DEFAULT 0.700 COMMENT 'λ: вплив попереднього профілю, формула (3)',
  `Тау_макс_днів` smallint unsigned NOT NULL DEFAULT 14 COMMENT 'τ_max, формула (7)',
  `Мін_повторних_помилок` smallint unsigned NOT NULL DEFAULT 2 COMMENT 'E_min, формула (12)',
  `Кількість_питань` smallint unsigned NOT NULL DEFAULT 20 COMMENT 'N, формули (10)-(11)',
  `Макс_з_теми` smallint unsigned NOT NULL DEFAULT 5 COMMENT 'Обмеження на кількість питань з однієї теми',
  `Активний` tinyint(1) NOT NULL DEFAULT 0,
  `Активний_ключ` tinyint GENERATED ALWAYS AS (IF(`Активний`, 1, NULL)) STORED COMMENT 'Не дає мати два активні набори',
  `Дата_створення` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id_параметрів`),
  UNIQUE KEY `параметри_активний_uq` (`Активний_ключ`),
  CONSTRAINT `параметри_ваги_chk` CHECK (`w1` >= 0 AND `w2` >= 0 AND `w3` >= 0 AND `w4` >= 0 AND `w1` + `w2` + `w3` + `w4` = 1),
  CONSTRAINT `параметри_частки_chk` CHECK (`r_w` BETWEEN 0 AND 1 AND `Поріг` BETWEEN 0 AND 1 AND `Лямбда` BETWEEN 0 AND 1),
  CONSTRAINT `параметри_кількості_chk` CHECK (`Тау_макс_днів` > 0 AND `Кількість_питань` > 0 AND `Макс_з_теми` > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ======================= Тести та історія =======================

-- Старі записи лишаються з Режим = NULL; поточний код вставляє рядки без нових колонок.
ALTER TABLE `тести_теорія`
  ADD COLUMN `Режим` varchar(20) DEFAULT NULL COMMENT 'діагностичний / адаптивний / випадковий; NULL для тестів до адаптивного модуля',
  ADD COLUMN `Дата_завершення` datetime DEFAULT NULL,
  ADD COLUMN `id_параметрів` int DEFAULT NULL COMMENT 'Набір параметрів, з яким згенеровано тест',
  ADD KEY `тести_теорія_fk_параметри` (`id_параметрів`),
  ADD CONSTRAINT `тести_теорія_fk_параметри` FOREIGN KEY (`id_параметрів`) REFERENCES `параметри_адаптивності` (`id_параметрів`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  ADD CONSTRAINT `тести_теорія_режим_chk` CHECK (`Режим` IN ('діагностичний', 'адаптивний', 'випадковий'));

-- Рядок створюється під час генерації тесту (джерело, пріоритет), відповідь дописується потім.
CREATE TABLE `історія_відповідей` (
  `id_текстування` int NOT NULL,
  `id_питання` int NOT NULL,
  `id_студент` int DEFAULT NULL COMMENT 'Копія з тести_теорія для швидкого пошуку; NULL, якщо тест проходив інструктор',
  `Порядок` smallint unsigned NOT NULL COMMENT 'Номер питання в тесті, з 1',
  `Джерело` varchar(20) NOT NULL COMMENT 'Чому питання потрапило в тест',
  `Пріоритет` decimal(6,5) DEFAULT NULL COMMENT 'P_{s,q} на момент генерації, формула (4)',
  `id_обраного_варіанту` int DEFAULT NULL,
  `Правильно` tinyint(1) DEFAULT NULL,
  `Час_мс` int unsigned DEFAULT NULL COMMENT 'Час відповіді',
  `Повторна_помилка` tinyint(1) DEFAULT NULL,
  `Майстерність_до` decimal(5,4) DEFAULT NULL,
  `Майстерність_після` decimal(5,4) DEFAULT NULL,
  `Дата_відповіді` datetime DEFAULT NULL,
  PRIMARY KEY (`id_текстування`, `id_питання`),
  UNIQUE KEY `історія_порядок_uq` (`id_текстування`, `Порядок`),
  KEY `історія_студент_питання` (`id_студент`, `id_питання`, `Дата_відповіді`),
  KEY `історія_fk1` (`id_питання`, `id_обраного_варіанту`),
  CONSTRAINT `історія_fk0` FOREIGN KEY (`id_текстування`) REFERENCES `тести_теорія` (`id_текстування`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `історія_fk1` FOREIGN KEY (`id_питання`) REFERENCES `питання` (`id_питання`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `історія_fk2` FOREIGN KEY (`id_питання`, `id_обраного_варіанту`) REFERENCES `варіант_відповіді` (`id_питання`, `id_варіанту`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `історія_fk3` FOREIGN KEY (`id_студент`) REFERENCES `студент` (`id_студент`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `історія_джерело_chk` CHECK (`Джерело` IN ('діагностика', 'слабка', 'утримання', 'випадкове')),
  CONSTRAINT `історія_майстерність_chk` CHECK (`Майстерність_до` BETWEEN 0 AND 1 AND `Майстерність_після` BETWEEN 0 AND 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ======================= Рекомендації =======================

CREATE TABLE `рекомендація` (
  `id_рекомендації` int NOT NULL AUTO_INCREMENT,
  `id_студент` int NOT NULL,
  `id_тема` int NOT NULL,
  `id_текстування` int DEFAULT NULL COMMENT 'Тест, після якого створено рекомендацію',
  `Причини` set('низька_майстерність', 'повторні_помилки', 'критичні_помилки') NOT NULL COMMENT 'Умови формули (12)',
  `Майстерність` decimal(5,4) NOT NULL COMMENT 'M_{s,t} на момент створення',
  `Дата_створення` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `Переглянуто` datetime DEFAULT NULL,
  PRIMARY KEY (`id_рекомендації`),
  KEY `рекомендація_студент` (`id_студент`, `Дата_створення`),
  KEY `рекомендація_fk1` (`id_тема`),
  KEY `рекомендація_fk2` (`id_текстування`),
  CONSTRAINT `рекомендація_fk0` FOREIGN KEY (`id_студент`) REFERENCES `студент` (`id_студент`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `рекомендація_fk1` FOREIGN KEY (`id_тема`) REFERENCES `тема` (`id_тема`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `рекомендація_fk2` FOREIGN KEY (`id_текстування`) REFERENCES `тести_теорія` (`id_текстування`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `рекомендація_причини_chk` CHECK (`Причини` <> ''),
  CONSTRAINT `рекомендація_майстерність_chk` CHECK (`Майстерність` BETWEEN 0 AND 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- Початковий активний набір параметрів (таблиця I статті + значення за замовчуванням).
INSERT INTO `параметри_адаптивності` (`Активний`) VALUES (1);
