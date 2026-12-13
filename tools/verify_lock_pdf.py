"""Verify the Android port's emitted PDF with two independent PDF readers.
Pass an unpacked PDFBox-Android 2.0.27.0 classes.jar from Maven Central.
The tiny JVM-only log stub never ships in CartaScan.
"""
from pathlib import Path
import os
import subprocess
import sys
import tempfile

import pymupdf
from pypdf import PdfReader

ROOT=Path(__file__).resolve().parents[1]
JAR=Path(sys.argv[1]).resolve(strict=True)
SOURCE=ROOT/'app/src/main/java/it/cartascan/app/PasswordPdf.java'
FIXTURE=ROOT/'tools/PasswordPdfFixture.java'
PASSWORD='CartaScan-test-42!'

with tempfile.TemporaryDirectory(prefix='cartascan-protected-pdf-') as name:
    work=Path(name)
    stub=work/'Log.java'
    stub.write_text('''package android.util;
public final class Log {
 public static int d(String t,String m) {return 0;}
 public static int d(String t,String m,Throwable e) {return 0;}
 public static int i(String t,String m) {return 0;}
 public static int i(String t,String m,Throwable e) {return 0;}
 public static int w(String t,String m) {return 0;}
 public static int w(String t,String m,Throwable e) {return 0;}
 public static int e(String t,String m) {return 0;}
 public static int e(String t,String m,Throwable e) {return 0;}
 public static int v(String t,String m) {return 0;}
 public static int v(String t,String m,Throwable e) {return 0;}
 public static boolean isLoggable(String t,int l) {return false;}
}
''',encoding='utf-8')
    input_file, output_file=work/'fixture.pdf',work/'protected.pdf'
    document=pymupdf.open()
    for title in ('Prima pagina CartaScan 42','Seconda pagina testo OCR 97'):
        document.new_page().insert_text((54,70),title,fontsize=18)
    document.save(input_file);document.close()
    subprocess.run(['javac','-encoding','UTF-8','-cp',str(JAR),'-d',str(work),str(SOURCE),str(FIXTURE),str(stub)],check=True)
    subprocess.run(['java','-cp',os.pathsep.join(map(str,(work,JAR))),'it.cartascan.app.PasswordPdfFixture',str(input_file),str(output_file)],check=True)
    reader=PdfReader(output_file)
    assert reader.is_encrypted
    enc=reader.trailer['/Encrypt']
    assert enc['/Length']==256 and enc['/R']==6 and enc['/CF']['/StdCF']['/CFM']=='/AESV3'
    assert not reader.decrypt('') and not reader.decrypt('wrong-password')
    assert reader.decrypt(PASSWORD) and len(reader.pages)==2
    assert 'OCR 97' in reader.pages[1].extract_text()
    with pymupdf.open(input_file) as plain,pymupdf.open(output_file) as protected:
        assert protected.needs_pass and not protected.authenticate('wrong-password')
        assert protected.authenticate(PASSWORD)
        assert plain[0].get_pixmap().samples==protected[0].get_pixmap().samples
    assert b'Seconda pagina testo OCR 97' not in output_file.read_bytes()
print('PASS: AES-256 R6, rejects empty/wrong password, two readers, searchable text and visual content retained.')
