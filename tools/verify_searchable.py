from pathlib import Path
import tempfile
import subprocess
import pymupdf
from pypdf import PdfReader

root=Path(__file__).resolve().parents[1]
src=root/'app/src/main/java/it/cartascan/app/SearchablePdf.java'
fixture=root/'tools/SearchablePdfFixture.java'
with tempfile.TemporaryDirectory(prefix='cartascan-pdf-test-') as name:
    d=Path(name)
    subprocess.run(['javac','-encoding','UTF-8','-d',str(d),str(src),str(fixture)],check=True)
    subprocess.run(['java','-cp',str(d),'it.cartascan.app.SearchablePdfFixture',str(d)],check=True)
    expected=['Prova CartaScan 42','Seconda pagina']
    with pymupdf.open(d/'searchable.pdf') as searchable, pymupdf.open(d/'plain.pdf') as baseline:
        assert len(searchable)==len(baseline)==2
        for idx, (page, plain) in enumerate(zip(searchable,baseline)):
            assert page.rect==plain.rect and ((idx==0)==(page.rect.height>page.rect.width))
            assert page.get_pixmap().samples==plain.get_pixmap().samples
            assert not plain.get_text().strip() and expected[idx] in page.get_text()
            hits=page.search_for(expected[idx])
            assert len(hits)==1 and hits[0].get_area()>0 and page.rect.contains(hits[0])
        assert 'Caff\u00e8 \u2013 citt\u00e0 e 25 \u20ac' in searchable[0].get_text()
    reader=PdfReader(d/'searchable.pdf',strict=True)
    assert 'Parentesi (A) [B] \\ barra' in reader.pages[0].extract_text()
    assert 'Termine verificabile 97' in reader.pages[1].extract_text()
print('PASS: two PDF readers, 2 pages, 2 orientations, search, accents, punctuation, and pixel-identical rendering.')
