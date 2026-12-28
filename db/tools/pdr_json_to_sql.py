"""Генерує SQL-імпорт банку питань з JSON, який дає pdr_pdf_parse.py.

Використання:
    python -I pdr_json_to_sql.py <parsed.json> <тека з картинками> <відповіді.txt> <вихід.sql>

Відповіді - таблиця з наказу ГСЦ МВС (answers_gsc_2025_225.txt): номер правильного
варіанта для кожного питання за номером розділу і номером питання в ньому.
Питання, для якого відповіді немає або вона виходить за кількість варіантів,
імпортується вимкненим (`Активне` = 0) і без правильного варіанта.

Імпорт іде однією транзакцією. Першими вставляються картинки: при повторному запуску
перша ж з них впаде на унікальному `Хеш`, клієнт mysql зупиниться, і транзакція
відкотиться, тож дублікатів не буде.
"""
import base64
import json
import re
import sys
from pathlib import Path

# Додаткові теми 40-63 стосуються лише певних категорій (А кирилична, решта латиниця).
CATEGORIES = [
    (range(40, 44), ["А1", "А"]),
    (range(44, 48), ["B1", "B"]),
    (range(48, 52), ["C1", "C"]),
    (range(52, 56), ["D1", "D"]),
    (range(56, 60), ["BE", "C1E", "CE", "D1E", "DE"]),
    (range(60, 64), ["T"]),
]


# Варіанти, яких бракує у вибірці PDF, з офіційного переліку ГСЦ: (тема, підтема, питання) -> тексти,
# що дописуються в кінець списку варіантів.
MISSING_OPTIONS = {
    (37, None, 44): ["Усі відповіді правильні."],   # у вибірці лише 3 варіанти, за наказом правильний 4-й
}


def lit(s):
    return "'" + s.replace("\\", "\\\\").replace("'", "''") + "'"


def mime(data):
    if data.startswith(b"\xff\xd8\xff"):
        return "image/jpeg"
    if data.startswith(b"\x89PNG"):
        return "image/png"
    raise SystemExit("Невідомий формат картинки")


def categories(number):
    for numbers, cats in CATEGORIES:
        if number in numbers:
            return cats
    return []


def load_answers(path):
    """{(розділ, підрозділ): {номер питання: номер правильного варіанта}}"""
    sections, cur = {}, None
    for ln in Path(path).read_text(encoding="utf-8").splitlines():
        ln = ln.strip()
        m = re.match(r"^#\s*(\d+)(?:\.(\d+))?\s*$", ln)
        if m:
            cur = (int(m.group(1)), int(m.group(2)) if m.group(2) else None)
            if cur in sections:
                raise SystemExit(f"Розділ {cur} у відповідях двічі")
            sections[cur] = {}
            continue
        if not ln or ln.startswith("#"):
            continue
        left, right = ln.split("|")
        qs = []
        for tok in left.split():
            if "-" in tok:
                a, b = map(int, tok.split("-"))
                qs += [str(x) for x in range(a, b + 1)]
            else:
                qs.append(tok)
        ans = right.split()
        if len(qs) != len(ans) or any((q == "_") != (a == "_") for q, a in zip(qs, ans)):
            raise SystemExit(f"Розділ {cur}: рядок не розбирається: {ln}")
        for q, a in zip(qs, ans):
            if q != "_":
                if int(q) in sections[cur]:
                    raise SystemExit(f"Розділ {cur}: питання {q} двічі")
                sections[cur][int(q)] = int(a)
    return sections


def main(json_path, images_dir, answers_path, out_path):
    d = json.loads(Path(json_path).read_text(encoding="utf-8"))
    topics = d["topics"]
    if d["warnings"]:
        raise SystemExit("У розборі є попередження, спершу виправ їх")
    answers = load_answers(answers_path)
    for t in topics:
        got = sorted(answers.get((t["number"], t["sub"]), {}))
        if got != list(range(1, t["total"] + 1)):
            raise SystemExit(f"Тема {t['number']}.{t['sub']}: у відповідях питання {got[:3]}..{got[-3:]}, "
                             f"очікується 1..{t['total']}")
    out = []
    w = out.append
    n_q = sum(len(t["questions"]) for t in topics)
    inactive = []
    w("-- Імпорт банку питань ПДР з PDR_vybirka_40.pdf (вибірка 40% офіційного переліку).")
    w(f"-- Тем: {len(topics)}, питань: {n_q}. Згенеровано db/tools/pdr_json_to_sql.py, не редагувати вручну.")
    w("-- Правильні відповіді: наказ ГСЦ МВС від 29.10.2025 № 225 (db/tools/answers_gsc_2025_225.txt).")
    w("-- Запускати як root після 001 і 002. Повторний запуск зупиниться на першій картинці")
    w("-- (дублікат Хеш) і нічого не змінить.")
    w("")
    w("SET NAMES utf8mb4;")
    w("USE `автошкола`;")
    w("START TRANSACTION;")
    w("")

    # ---------- картинки ----------
    w("-- ======================= Картинки =======================")
    img_var = {}
    for t in topics:
        for q in t["questions"]:
            for im in q["images"]:
                if im["sha256"] in img_var:
                    continue
                data = (Path(images_dir) / im["file"]).read_bytes()
                var = f"@img_{len(img_var) + 1}"
                img_var[im["sha256"]] = var
                w(f"INSERT INTO `зображення` (`Дані`, `Тип`, `Хеш`) VALUES "
                  f"(FROM_BASE64('{base64.b64encode(data).decode()}'), '{mime(data)}', '{im['sha256']}');")
                w(f"SET {var} = LAST_INSERT_ID();")
    w("")

    # ---------- теми ----------
    w("-- ======================= Теми =======================")
    for i, t in enumerate(topics, 1):
        sub = t["sub"] if t["sub"] is not None else "NULL"
        w(f"INSERT INTO `тема` (`Номер_розділу`, `Підрозділ`) VALUES ({t['number']}, {sub});")
        w(f"SET @t_{i} = LAST_INSERT_ID();")
        w(f"INSERT INTO `тема_текст` (`id_тема`, `Мова`, `Назва`) VALUES (@t_{i}, 'ua', {lit(t['name'])});")
    w("")

    # ---------- питання ----------
    for i, t in enumerate(topics, 1):
        label = f"{t['number']}" + (f".{t['sub']}" if t["sub"] else "")
        w(f"-- ======================= Тема {label}. {t['name']} =======================")
        cats = categories(t["number"])
        for q in t["questions"]:
            if len(q["images"]) > 1:
                raise SystemExit(f"Питання {label}/{q['number']} має кілька картинок")
            img = img_var[q["images"][0]["sha256"]] if q["images"] else "NULL"
            for text in MISSING_OPTIONS.get((t["number"], t["sub"], q["number"]), []):
                q["options"].append({"number": len(q["options"]) + 1, "text": text})
                w(f"-- Варіант {len(q['options'])} відсутній у вибірці, текст з офіційного переліку ГСЦ.")
            correct = answers[(t["number"], t["sub"])][q["number"]]
            active = 1
            if not 1 <= correct <= len(q["options"]):
                inactive.append(f"{label}/{q['number']}")
                w(f"-- За наказом правильний варіант {correct}, а у вибірці варіантів {len(q['options'])}:"
                  " питання вимкнене, доки не буде повного тексту.")
                correct, active = None, 0
            w(f"INSERT INTO `питання` (`id_тема`, `Номер_в_темі`, `id_зображення`, `Активне`) "
              f"VALUES (@t_{i}, {q['number']}, {img}, {active});")
            w("SET @q = LAST_INSERT_ID();")
            w(f"INSERT INTO `питання_текст` (`id_питання`, `Мова`, `Текст`) VALUES (@q, 'ua', {lit(q['text'])});")
            for o in q["options"]:
                w(f"INSERT INTO `варіант_відповіді` (`id_питання`, `Правильний`, `Порядок`) "
                  f"VALUES (@q, {int(o['number'] == correct)}, {o['number']});")
                w(f"INSERT INTO `варіант_текст` (`id_варіанту`, `Мова`, `Текст`) "
                  f"VALUES (LAST_INSERT_ID(), 'ua', {lit(o['text'])});")
            if cats:
                w("INSERT INTO `питання_категорія` (`id_питання`, `Категорія`) VALUES "
                  + ", ".join(f"(@q, {lit(c)})" for c in cats) + ";")
        w("")

    w("COMMIT;")
    Path(out_path).write_text("\n".join(out) + "\n", encoding="utf-8", newline="\n")
    print(f"картинок: {len(img_var)}, тем: {len(topics)}, питань: {n_q}, "
          f"розмір: {Path(out_path).stat().st_size / 1e6:.1f} МБ")
    print(f"вимкнено без відповіді: {len(inactive)} {inactive}")


if __name__ == "__main__":
    main(*sys.argv[1:5])
