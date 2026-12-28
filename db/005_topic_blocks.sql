-- Блоки тем: кожна тема належить рівно одному блоку (`тема`.`id_блоку`).
--
-- Блоки 1-9 спільні для всіх категорій. У блоці 10, крім спільних тем 21, 22, 23, 31,
-- лежать теми всіх категорій (40-63); які з них показувати, визначає `питання_категорія`.
--
-- Запускати як root після 003.

SET NAMES utf8mb4;
USE `автошкола`;

-- Сервер працює в нестрогому режимі; тут потрібна помилка, а не тиха заміна NULL на 0.
SET SESSION sql_mode = CONCAT(@@SESSION.sql_mode, ',STRICT_TRANS_TABLES');

CREATE TABLE `блок` (
  `id_блоку` int NOT NULL AUTO_INCREMENT,
  `Порядок` tinyint unsigned NOT NULL COMMENT 'Номер блоку, задає порядок показу',
  PRIMARY KEY (`id_блоку`),
  UNIQUE KEY `блок_порядок_uq` (`Порядок`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `блок_текст` (
  `id_блоку` int NOT NULL,
  `Мова` char(2) NOT NULL COMMENT 'Код мови LanguageManager: ua, en',
  `Назва` varchar(150) NOT NULL,
  PRIMARY KEY (`id_блоку`, `Мова`),
  CONSTRAINT `блок_текст_fk0` FOREIGN KEY (`id_блоку`) REFERENCES `блок` (`id_блоку`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `блок_текст_мова_chk` CHECK (`Мова` IN ('ua', 'en'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

INSERT INTO `блок` (`Порядок`) VALUES (1), (2), (3), (4), (5), (6), (7), (8), (9), (10);

INSERT INTO `блок_текст` (`id_блоку`, `Мова`, `Назва`)
SELECT б.`id_блоку`, 'ua', CASE б.`Порядок`
    WHEN 1 THEN 'Загальні положення і право'
    WHEN 2 THEN 'Пішоходи, пасажири та інші учасники'
    WHEN 3 THEN 'Знаки і розмітка'
    WHEN 4 THEN 'Перехрестя'
    WHEN 5 THEN 'Маневрування та обгін'
    WHEN 6 THEN 'Швидкість і особливі умови руху'
    WHEN 7 THEN 'Зупинка і стоянка'
    WHEN 8 THEN 'Безпечне водіння'
    WHEN 9 THEN 'Домедична допомога'
    WHEN 10 THEN 'Транспортний засіб і категорія'
  END
FROM `блок` б;

ALTER TABLE `тема`
  ADD COLUMN `id_блоку` int DEFAULT NULL AFTER `id_тема`;

-- Підрозділи 8.1, 8.2 і 16.1, 16.2 мають Номер_розділу 8 і 16, тож ідуть разом.
UPDATE `тема` т
JOIN `блок` б ON б.`Порядок` = CASE
    WHEN т.`Номер_розділу` IN (1, 2, 3, 29, 32, 36, 38, 39) THEN 1
    WHEN т.`Номер_розділу` IN (4, 5, 6, 7, 17, 18, 26)      THEN 2
    WHEN т.`Номер_розділу` IN (30, 33, 34)                  THEN 3
    WHEN т.`Номер_розділу` IN (8, 16)                       THEN 4
    WHEN т.`Номер_розділу` IN (9, 10, 11, 13, 14, 19)       THEN 5
    WHEN т.`Номер_розділу` IN (12, 20, 24, 25, 27, 28)      THEN 6
    WHEN т.`Номер_розділу` = 15                             THEN 7
    WHEN т.`Номер_розділу` = 35                             THEN 8
    WHEN т.`Номер_розділу` = 37                             THEN 9
    WHEN т.`Номер_розділу` IN (21, 22, 23, 31)              THEN 10
    WHEN т.`Номер_розділу` BETWEEN 40 AND 63                THEN 10
  END
SET т.`id_блоку` = б.`id_блоку`;

-- Впаде з помилкою, якщо якась тема лишилась без блоку.
ALTER TABLE `тема`
  MODIFY `id_блоку` int NOT NULL COMMENT 'Блок, до якого належить тема',
  ADD KEY `тема_блок` (`id_блоку`),
  ADD CONSTRAINT `тема_fk_блок` FOREIGN KEY (`id_блоку`) REFERENCES `блок` (`id_блоку`) ON DELETE RESTRICT ON UPDATE RESTRICT;
