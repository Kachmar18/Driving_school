"""Розбирає PDF з вибіркою питань ПДР у JSON: теми, питання, варіанти, ілюстрації.

Використання:
    python -I pdr_pdf_parse.py <вибірка.pdf> <робоча_тека> <вихід.json> [<шлях до pdftohtml>]

Як влаштований PDF (зібраний MuPDF): кожна сторінка складається з кількох Form XObject.
Кожен з них малює ЦІЛУ сторінку оригінального переліку ("fullpage"), зсунуту по вертикалі
(/Matrix), а видно лише смугу /BBox з одним питанням чи заголовком. Звичайне витягування
тексту клиппінг ігнорує і бачить усі приховані копії. Тому скрипт:
  1. читає структуру PDF (stdlib): для кожної сторінки список (fullpage, BBox, зсув);
  2. дописує до PDF інкрементне оновлення з окремим каталогом, де кожна fullpage
     стоїть на власній сторінці без клиппінгу, і проганяє його через `pdftohtml -xml`;
  3. для кожної смуги бере з її fullpage лише текст і картинки всередині BBox,
     у порядку смуг на сторінці, і розбирає цей потік на теми, питання і варіанти.
Кількість питань і питань з фото в кожній темі звіряється з таблицею на сторінках 1-2.
"""
import collections
import hashlib
import json
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zlib
from pathlib import Path

TOPIC_ROW = re.compile(r"^(\d+)(?:\.(\d+))?$")
HEADER = re.compile(r"^(\d+)(?:\.(\d+))?\.\s*(.+)$")
QUESTION = re.compile(r"^(\d+)\.\s*(.*)$")
OPTION = re.compile(r"^(\d)\)\s*(.*)$")
LINE_TOLERANCE = 4


# ======================= структура PDF =======================

class Pdf:
    def __init__(self, path):
        self.data = Path(path).read_bytes()
        self.offs = {int(m.group(1)): m.start()
                     for m in re.finditer(rb"(?<![\d])(\d+)\s+0\s+obj\b", self.data)}

    def obj(self, n):
        s = self.offs[n]
        return self.data[s:self.data.index(b"endobj", s)]

    def head(self, n):
        o = self.obj(n)
        return o[:o.index(b"stream")] if b"stream" in o else o

    def stream(self, n):
        o = self.obj(n)
        i = o.index(b"stream") + 6
        i += 2 if o[i:i + 2] == b"\r\n" else 1 if o[i:i + 1] == b"\n" else 0
        raw = o[i:o.rindex(b"endstream")]
        return zlib.decompress(raw) if b"FlateDecode" in o[:i] else raw

    def refs(self, blob):
        return [int(x) for x in re.findall(rb"(\d+)\s+0\s+R", blob)]

    def pages(self):
        root = int(re.search(rb"/Root\s+(\d+)", self.data[self.data.rindex(b"trailer"):]).group(1))
        pages_id = int(re.search(rb"/Pages\s+(\d+)", self.obj(root)).group(1))
        return self.refs(re.search(rb"/Kids\s*\[(.*?)\]", self.obj(pages_id), re.S).group(1))

    def strips(self, page_id):
        """Смуги сторінки: [(fullpage_id, y0, y1, dy)] у порядку малювання."""
        page = self.obj(page_id)
        res = re.search(rb"/Resources\s+(\d+)\s+0\s+R", page)
        res_blob = self.obj(int(res.group(1))) if res else page
        xobjs = {k: int(v) for k, v in re.findall(rb"/(fzFrm\d+)\s+(\d+)\s+0\s+R", res_blob)}
        contents = re.search(rb"/Contents\s*(\[(.*?)\]|(\d+)\s+0\s+R)", page, re.S)
        out = []
        for c in self.refs(contents.group(1)):
            for name in re.findall(rb"/(fzFrm\d+)\s+Do", self.stream(c)):
                h = self.head(xobjs[name])
                fp = int(re.search(rb"/fullpage\s+(\d+)", h).group(1))
                bbox = [float(x) for x in re.search(rb"/BBox\s*\[([^\]]*)\]", h).group(1).split()]
                mat = [float(x) for x in re.search(rb"/Matrix\s*\[([^\]]*)\]", h).group(1).split()]
                if mat[:4] != [1, 0, 0, 1]:
                    raise SystemExit(f"Неочікувана матриця {mat} на сторінці {page_id}")
                out.append((fp, bbox[1], bbox[3], mat[5]))
        return out

    def write_unclipped(self, fullpages, path):
        """Дописує інкрементне оновлення: новий каталог, де кожна fullpage - окрема сторінка."""
        size = int(re.search(rb"/Size\s+(\d+)", self.data[self.data.rindex(b"trailer"):]).group(1))
        prev = int(self.data[self.data.rindex(b"startxref") + 9:].split()[0])
        out = bytearray(self.data)
        if not out.endswith(b"\n"):
            out += b"\n"
        offsets, n = [], size
        pages_id, cat_id = n, n + 1
        n += 2
        page_ids = []

        def add(num, body):
            offsets.append((num, len(out)))
            out.extend(b"%d 0 obj\n" % num + body + b"\nendobj\n")

        for fp in fullpages:
            content_id, page_id = n, n + 1
            n += 2
            add(content_id, b"<</Length 8>>\nstream\n/fp Do\n\nendstream")
            add(page_id, b"<</Type/Page/Parent %d 0 R/MediaBox[0 0 595.30398 841.8898]"
                         b"/Resources<</XObject<</fp %d 0 R>>>>/Contents %d 0 R>>" % (pages_id, fp, content_id))
            page_ids.append(page_id)
        add(pages_id, b"<</Type/Pages/Kids[" + b" ".join(b"%d 0 R" % p for p in page_ids)
            + b"]/Count %d>>" % len(page_ids))
        add(cat_id, b"<</Type/Catalog/Pages %d 0 R>>" % pages_id)
        xref = len(out)
        offsets.sort()
        out += b"xref\n%d %d\n" % (size, n - size)
        for _, off in offsets:
            out += b"%010d 00000 n \n" % off
        out += b"trailer\n<</Size %d/Root %d 0 R/Prev %d>>\nstartxref\n%d\n%%%%EOF\n" % (n, cat_id, prev, xref)
        Path(path).write_bytes(out)


# ======================= розбір =======================

def node_text(el):
    return "".join(el.itertext())


def clean(s):
    return re.sub(r"\s+", " ", s).strip()


def join_lines(a, b):
    if not a:
        return b
    if re.search(r"\w-$", a):          # "дорожньо-" + "транспортної"
        return a + b
    return a + " " + b


def mostly_upper(s):
    letters = [c for c in s if c.isalpha()]
    return bool(letters) and sum(c.isupper() for c in letters) / len(letters) > 0.8


def topic_table(pages):
    topics = []
    for page in pages:
        rows = {}
        for t in page.findall("text"):
            rows.setdefault(int(t.get("top")), []).append((int(t.get("left")), clean(node_text(t))))
        for top in sorted(rows):
            cells = sorted(rows[top])
            m = TOPIC_ROW.match(cells[0][1]) if cells[0][0] < 120 else None
            if not m or len(cells) < 3:
                continue
            nums = " ".join(c[1] for c in cells[2:]).split()
            total, selected, with_photo = (int(x) for x in nums[:3])
            topics.append({"number": int(m.group(1)), "sub": int(m.group(2)) if m.group(2) else None,
                           "name": cells[1][1], "total": total, "selected": selected,
                           "with_photo": with_photo, "questions": []})
    return topics


def parse(pdf_path, workdir, pdftohtml):
    workdir = Path(workdir)
    workdir.mkdir(parents=True, exist_ok=True)
    pdf = Pdf(pdf_path)
    page_ids = pdf.pages()
    layout = [pdf.strips(p) for p in page_ids]
    fullpages = list(dict.fromkeys(fp for strips in layout for fp, *_ in strips))
    fp_index = {fp: i for i, fp in enumerate(fullpages)}

    unclipped = workdir / "unclipped.pdf"
    pdf.write_unclipped(fullpages, unclipped)
    for name, src in (("orig", pdf_path), ("unclipped", unclipped)):
        subprocess.run([pdftohtml, "-xml", "-q", "-enc", "UTF-8", "-nodrm", str(src), str(workdir / name)],
                       check=True)
    orig_pages = ET.parse(workdir / "orig.xml").getroot().findall("page")
    fp_pages = ET.parse(workdir / "unclipped.xml").getroot().findall("page")
    if len(fp_pages) != len(fullpages):
        raise SystemExit(f"pdftohtml дав {len(fp_pages)} сторінок, очікувалось {len(fullpages)}")

    topics = topic_table(orig_pages[:2])

    # ---------- потік видимих рядків і картинок ----------
    stream = []          # ("line", ...) | ("image", ...)
    for pno, strips in enumerate(layout, 1):
        if pno <= 2:
            continue
        for fp, y0, y1, dy in sorted(strips, key=lambda s: -(s[2] + s[3])):
            page = fp_pages[fp_index[fp]]
            scale = int(page.get("height")) / 841.8898
            top_px, bottom_px = (841.8898 - y1) * scale, (841.8898 - y0) * scale
            shift = dy * scale
            frags = []
            for t in page.findall("text"):
                txt = node_text(t)
                top, h = int(t.get("top")), int(t.get("height"))
                if txt.strip() and top_px <= top + h / 2 <= bottom_px:
                    frags.append({"top": top, "left": int(t.get("left")), "text": txt,
                                  "bold": t.find(".//b") is not None})
            frags.sort(key=lambda f: (f["top"], f["left"]))
            lines = []
            for f in frags:
                if lines and abs(f["top"] - lines[-1]["top"]) <= LINE_TOLERANCE:
                    lines[-1]["frags"].append(f)
                else:
                    lines.append({"top": f["top"], "frags": [f]})
            items = []
            for ln in lines:
                fr = sorted(ln["frags"], key=lambda f: f["left"])
                text = clean(" ".join(f["text"] for f in fr))
                if text.isdigit() or not any(c.isalnum() for c in text):
                    continue           # номер сторінки оригіналу або залишок розмітки на кшталт ")"
                # жирний, якщо жирним набрана більшість літер ("27." буває звичайним, а текст жирним)
                weight = lambda f: sum(c.isalnum() for c in f["text"])
                bold = sum(weight(f) for f in fr if f["bold"]) * 2 > sum(weight(f) for f in fr)
                items.append((ln["top"], ("line", text, bold, pno, ln["top"] - shift)))
            for im in page.findall("image"):
                top, h = int(im.get("top")), int(im.get("height"))
                visible = min(bottom_px, top + h) - max(top_px, top)
                if visible > min(h, bottom_px - top_px) * 0.5:
                    items.append((top, ("image", im.get("src"), pno, top - shift,
                                        int(im.get("width")), h)))
            stream.extend(item for _, item in sorted(items, key=lambda x: x[0]))

    # ---------- теми, питання, варіанти ----------
    warnings = []
    topic_idx, q, state = -1, None, None
    for item in stream:
        if item[0] == "image":
            _, src, pno, top, w, h = item
            if q is None:
                warnings.append(f"Картинка поза питанням, стор. {pno}: {src}")
                continue
            data = Path(src).read_bytes()
            sha = hashlib.sha256(data).hexdigest()
            if all(i["sha256"] != sha for i in q["images"]):
                q["images"].append({"file": Path(src).name, "sha256": sha, "page": pno,
                                    "width": w, "height": h})
            continue
        _, text, bold, pno, top = item
        hm = HEADER.match(text)
        if bold and hm and mostly_upper(hm.group(3)):
            topic_idx += 1
            if topic_idx >= len(topics):
                raise SystemExit(f"Зайвий заголовок теми на стор. {pno}: {text}")
            tp = topics[topic_idx]
            num, sub = int(hm.group(1)), int(hm.group(2)) if hm.group(2) else None
            if (num, sub) != (tp["number"], tp["sub"]):
                warnings.append(f"Заголовок «{text}» на стор. {pno} не збігся з темою "
                                f"{tp['number']}.{tp['sub']} з таблиці")
            q, state = None, "header"
            continue
        if state == "header" and bold and mostly_upper(text):
            continue                    # другий рядок заголовка
        qm = QUESTION.match(text)
        if bold and qm:
            q = {"number": int(qm.group(1)), "text": qm.group(2), "options": [], "images": [], "page": pno}
            topics[topic_idx]["questions"].append(q)
            state = "question"
            continue
        om = OPTION.match(text)
        if om and not bold and q is not None:
            q["options"].append({"number": int(om.group(1)), "text": om.group(2)})
            state = "option"
            continue
        if q is None:
            warnings.append(f"Рядок поза питанням, стор. {pno}: {text}")
        elif state == "question":
            if not bold:
                warnings.append(f"Нежирне продовження питання, стор. {pno}: {text}")
            q["text"] = join_lines(q["text"], text)
        else:
            q["options"][-1]["text"] = join_lines(q["options"][-1]["text"], text)

    # ---------- перевірки ----------
    for tp in topics:
        label = f"{tp['number']}" + (f".{tp['sub']}" if tp["sub"] else "")
        n = len(tp["questions"])
        n_img = sum(1 for qq in tp["questions"] if qq["images"])
        if n != tp["selected"]:
            warnings.append(f"Тема {label}: питань {n}, у таблиці {tp['selected']}")
        if n_img != tp["with_photo"]:
            warnings.append(f"Тема {label}: з фото {n_img}, у таблиці {tp['with_photo']}")
        nums = [qq["number"] for qq in tp["questions"]]
        if len(set(nums)) != len(nums) or nums != sorted(nums):
            warnings.append(f"Тема {label}: номери питань не зростають або повторюються: {nums}")
        for qq in tp["questions"]:
            opts = [o["number"] for o in qq["options"]]
            if opts != list(range(1, len(opts) + 1)) or len(opts) < 2:
                warnings.append(f"Питання {label}/{qq['number']}: варіанти {opts}")
            if not qq["text"].strip():
                warnings.append(f"Питання {label}/{qq['number']}: порожній текст")
            if any(not o["text"].strip() for o in qq["options"]):
                warnings.append(f"Питання {label}/{qq['number']}: порожній варіант")
    return {"topics": topics, "warnings": warnings}


if __name__ == "__main__":
    pdf_path, workdir, out_json = sys.argv[1:4]
    pdftohtml = sys.argv[4] if len(sys.argv) > 4 else "pdftohtml"
    result = parse(pdf_path, workdir, pdftohtml)
    Path(out_json).write_text(json.dumps(result, ensure_ascii=False, indent=1), encoding="utf-8")
    qs = [q for t in result["topics"] for q in t["questions"]]
    print(f"тем: {len(result['topics'])}, питань: {len(qs)}, з фото: {sum(1 for q in qs if q['images'])}, "
          f"з кількома фото: {sum(1 for q in qs if len(q['images']) > 1)}, "
          f"варіантів: {sum(len(q['options']) for q in qs)}")
    print(f"попереджень: {len(result['warnings'])}")
    for w in result["warnings"][:80]:
        print(" -", w)
