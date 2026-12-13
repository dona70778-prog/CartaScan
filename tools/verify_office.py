from pathlib import Path
import tempfile
import subprocess
import zipfile
import posixpath
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = ROOT / "app/src/main/java/it/cartascan/app"
FIXTURE = ROOT / "tools/OfficeExportFixture.java"
REL_NS = "{http://schemas.openxmlformats.org/package/2006/relationships}"
DOC_NS = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"
XLS_NS = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"
PPT_NS = "{http://schemas.openxmlformats.org/drawingml/2006/main}"
SAMPLE = 'Caff\u00e8 \u2013 citt\u00e0 e 25 \u20ac <a>& " \U0001f4f7'

def validate_package(file):
    with zipfile.ZipFile(file) as package:
        members = package.namelist()
        assert package.testzip() is None
        assert len(set(members)) == len(members)
        assert "[Content_Types].xml" in members and "_rels/.rels" in members
        xmls = {n: ET.fromstring(package.read(n)) for n in members}
        for name, element in xmls.items():
            if not name.endswith(".rels"):
                continue
            base = "" if name == "_rels/.rels" else name.split("/_rels/")[0]
            for rel in element.findall(f"{REL_NS}Relationship"):
                target = posixpath.normpath(posixpath.join(base, rel.get("Target")))
                assert target in members, (name, target)
        return xmls

with tempfile.TemporaryDirectory(prefix="cartascan-office-") as temp:
    d = Path(temp)
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(d), str(PACKAGE / "OfficeExport.java"), str(FIXTURE)], check=True)
    subprocess.run(["java", "-cp", str(d), "it.cartascan.app.OfficeExportFixture", str(d)], check=True)
    word = validate_package(d / "ocr.docx")["word/document.xml"]
    assert SAMPLE in [i.text for i in word.iter(f"{DOC_NS}t")]
    assert len(list(word.iter(f"{DOC_NS}br"))) == 1
    assert len(list(word.iter(f"{DOC_NS}tab"))) == 1
    cells = validate_package(d / "ocr.xlsx")["xl/worksheets/sheet1.xml"]
    formula = next(c for c in cells.iter(f"{XLS_NS}c") if c.attrib["r"] == "D3")
    assert formula.attrib["t"] == "inlineStr" and formula.find(f".//{XLS_NS}t").text == "=SUM(1,2)"
    ppt = validate_package(d / "ocr.pptx")
    slides = [p for n, p in ppt.items() if n.startswith("ppt/slides/slide") and n.endswith(".xml")]
    assert len(slides) >= 4
    ppt_text = [i.text for slide in slides for i in slide.iter(f"{PPT_NS}t")]
    assert SAMPLE in ppt_text and "Pagina 2" in ppt_text and "Ultima riga pagina 1" in ppt_text
    print("PASS: well-formed OOXML, all ZIP relationships, accents, punctuation, formula-safe OCR, tabs and continuation slides.")

    try:
        from docx import Document
        from openpyxl import load_workbook
        from pptx import Presentation
    except ImportError:
        print("SKIP: optional compatibility readers (python-docx, openpyxl, python-pptx) not installed")
    else:
        doc = Document(d / "ocr.docx")
        assert any(p.text == SAMPLE for p in doc.paragraphs)
        assert any(p.text == "Pagina due\tColonna" for p in doc.paragraphs)
        with (d / "ocr.xlsx").open("rb") as f:
            book = load_workbook(f, read_only=False)
            sheet = book["Testo OCR"]
            assert sheet["D2"].value == SAMPLE
            assert sheet["D3"].value == "=SUM(1,2)" and sheet["D3"].data_type == "s"
            assert sheet["D4"].value == "x" * 1000 and sheet["D5"].value == "x" * 200
            assert (sheet["B4"].value, sheet["B5"].value, sheet["C4"].value, sheet["C5"].value) == (3, 3, 1, 2)
            book.close()
        slidebook = Presentation(d / "ocr.pptx")
        assert len(slidebook.slides) >= 4
        assert any(SAMPLE in box.text for slide in slidebook.slides for box in slide.shapes if box.has_text_frame)
        print("PASS: python-docx, openpyxl, python-pptx open the real exports and recover editable text.")
