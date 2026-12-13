"""Render the CartaScan README illustrations locally (Python + Playwright, Microsoft Edge)."""
from html import escape
from pathlib import Path
from xml.etree import ElementTree as ET
from playwright.sync_api import sync_playwright

root = Path(__file__).resolve().parents[1]
src = root / 'app/src/main/res/drawable'
out = root / 'docs/images'
ns = '{http://schemas.android.com/apk/res/android}'
edge = r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'

def svg(name):
    elem=ET.parse(src/f'{name}.xml').getroot()
    def prop(e,k,default=''):
        return e.attrib.get(ns+k,default)
    def paint(c):
        return 'none' if c in ('','@android:color/transparent','#00000000') else c
    segments=[]
    for node in elem:
        if node.tag=='path':
            d=escape(prop(node,'pathData'),quote=True)
            fill=paint(prop(node,'fillColor'))
            stroke=paint(prop(node,'strokeColor'))
            width=prop(node,'strokeWidth','0')
            cap=prop(node,'strokeLineCap','butt')
            join=prop(node,'strokeLineJoin','miter')
            rule='evenodd' if prop(node,'fillType')=='evenOdd' else 'nonzero'
            segments.append(f'<path d="{d}" fill="{fill}" fill-rule="{rule}" stroke="{stroke}" stroke-width="{width}" stroke-linecap="{cap}" stroke-linejoin="{join}"/>')
    w,h=prop(elem,'viewportWidth'),prop(elem,'viewportHeight')
    return f'<svg aria-hidden="true" viewBox="0 0 {w} {h}">{"".join(segments)}</svg>'

icons={n:svg(f'cartoon_{n}') for n in ('scan','qr','import','id','backup','word','excel','powerpoint','folder','tools')}

def action(name,label,main=False):
    return f'<div class="action {"action-main" if main else ""}">{icons[name]}<strong>{label}</strong></div>'

def office(with_format=False, selected=False):
    names=[('word','Word','DOCX'),('excel','Excel','XLSX'),('powerpoint','PowerPoint','PPTX')]
    return '<div class="office-grid">'+''.join(
        f'<div class="tile {"tile-active" if selected and i==0 else ""}">{icons[k]}<b>{name}</b>'
        + (f'<span>{ext}</span>' if with_format else '')+'</div>' for i,(k,name,ext) in enumerate(names))+'</div>'

def header(title='Il tuo scanner'):
    return '<div class="topbar"><div class="mark">'+icons['scan']+'</div><div><div class="brand">CARTASCAN</div><div class="top-title">'+title+'</div></div><div class="update">Aggiorna</div></div>'

def status(light=False):
    return f'''<div class="status {"dark" if light else ""}"><span>9:41</span><svg aria-hidden="true" viewBox="0 0 64 18"><g fill="currentColor"><path d="M2 14h3V9H2zm5 0h3V7H7zm5 0h3V4h-3zm5 0h3V1h-3z"/><path d="M25 5a12 12 0 0 1 16 0l-2 2a9 9 0 0 0-12 0zm4 4a6 6 0 0 1 8 0l-2 2a3 3 0 0 0-4 0z"/><circle cx="33" cy="13" r="1.5"/><rect x="47" y="5" width="12" height="8" rx="1"/><rect x="61" y="6" width="2" height="6" rx="1"/></g><rect x="45" y="3" width="16" height="12" rx="2" fill="none" stroke="currentColor"/></svg></div>'''

home=header()+f'''
<div class="body">
 <div class="panel capture">
  <small>NUOVO DOCUMENTO</small><h2>Scansiona un foglio</h2>
  <p>Inquadra la pagina e controlla il ritaglio prima di salvare.</p>
  {action('scan','Scansiona documento',True)}
  <div class="twocol">{action('qr','Scansiona QR')}{action('import','Importa file')}</div>
 </div>
 <div class="panel office-home"><h3>Esporta in Office</h3><p>Scegli il formato, poi una scansione.</p>{office()}</div>
 <div class="twocol">{action('id','Documenti d’identità')}{action('backup','Protezione e backup')}</div>
 <p class="device-note">Le scansioni restano sul dispositivo.</p>
 <h3 class="archive">Archivio</h3><p class="archive-sub">Ritrova le scansioni per nome o cartella.</p>
</div>'''

editor=f'''
<div class="editor">
  <h2>Modifica pagina</h2>
  <div class="preview">
    <article class="page">
     <div class="paper-kicker">CAMPIONE FITTIZIO <span>01</span></div>
     <h3>Scheda prova</h3>
     <p>Controllo di un documento dimostrativo</p>
     <div class="paper-rule"><b>Riferimento</b><span>DEMO-017</span></div>
     <div class="paper-rule"><b>Data</b><span>12 dicembre 2026</span></div>
     <div class="paper-rule"><b>Esito</b><span>Verifica completata</span></div>
     <div class="paper-mark">ESEMPIO</div>
     <div class="sign-label">Firma illustrativa</div>
     <svg class="hand" viewBox="0 0 180 44" aria-label="Segno di firma fittizio"><path fill="none" stroke="#142a65" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" d="M3 32C21 32 41 17 42 5S25 23 23 38C40 35 50 18 51 24c-.5 7-5 11 0 11 8 0 18-18 17-11-2 7-4 10-1 10 8-.5 17-15 20-12 3 3-6 10-1 11 8-.5 16-10 20-10 3 0 4 5 4 8s13-1 17-4M2 42c41-7 96-3 155-11"/></svg>
    </article>
  </div>
  <p class="hint">Firma: disegna direttamente sulla pagina. Non è una firma digitale.</p>
  <div class="edit-group"><span class="active">Firma</span><span>Testo</span><span>Filigrana</span><span>Oscura</span></div>
  <div class="edit-group end"><span>Annulla ultimo</span><span>Esci</span><strong>Crea copia</strong></div>
</div>'''

archive=header()+f'''
<div class="body">
 <div class="panel capture">
  <small>NUOVO DOCUMENTO</small><h2>Scansiona un foglio</h2>
  <p>Inquadra la pagina e controlla il ritaglio prima di salvare.</p>
  {action('scan','Scansiona documento',True)}
  <div class="twocol">{action('qr','Scansiona QR')}{action('import','Importa file')}</div>
 </div>
 <div class="panel office-home"><h3>Esporta in Office</h3><p>Scegli il formato, poi una scansione.</p>{office()}</div>
 </div>
 <div class="scrim"></div>
 <div class="dialog">
  <h2>Scegli una scansione ·<br> Word · DOCX</h2>
  <div class="choice"><span>Scheda prova — copia modificata</span><small>1 pagina · Demo</small></div>
  <div class="choice"><span>Riepilogo materiali</span><small>2 pagine · Demo</small></div>
  <div class="choice"><span>Presentazione campione</span><small>3 pagine · Demo</small></div>
  <div class="dialog-end">Annulla</div>
 </div>'''

cards={
 'home-acciaio.png': dict(num='01 / 03', section='ACQUISIZIONE', title='Uno scanner,<br>una sola schermata.', desc='Scansioni, QR e importazione in primo piano. I tre formati Office sono già a portata di mano.', notes='<span>QR &amp; documenti</span><span>Archivio locale</span>', frame=home),
 'editor.png': dict(num='02 / 03', section='MODIFICA PAGINA', title='La copia è tua.<br>L’originale resta.',desc='Aggiungi firma disegnata, testo o filigrana, oppure oscura un dato. «Crea copia» conserva la scansione originale.', notes='<span>Firma e annotazioni</span><span>Copia separata</span>', frame=editor, light=True),
 'office.png': dict(num='03 / 03', section='ESPORTAZIONE OFFICE', title='Dal foglio<br>al formato giusto.',desc='Scegli un formato, poi la scansione. Hai a disposizione Word, Excel e PowerPoint.', notes=office(with_format=True,selected=True), frame=archive),
}

style=r"""
* {box-sizing:border-box}
:root{--ink:#232831;--steel:#363d47;--slate:#465260;--paper:#eff1f4;--muted:#515b68;--orange:#ffbe80}
html,body{margin:0;width:1120px;height:680px;overflow:hidden}
body{font-family:"Segoe UI",sans-serif;background:#272e37;color:white}
main{width:100%;height:100%;position:relative;display:grid;grid-template-columns:610px 510px;align-items:center;background:radial-gradient(ellipse at 86% 37%,#667482 0%,transparent 55%),linear-gradient(125deg,#202730,#343d48 65%,#283039)}
main::before{content:"";position:absolute;inset:0;pointer-events:none;opacity:.22;background:repeating-linear-gradient(0deg,#adbaba20 0px,#adbaba20 1px,transparent 1px,transparent 4px)}
.info{padding:0 62px 10px 69px;position:relative}
.meta{display:flex;align-items:center;gap:14px;color:#ffbe80;font-weight:770;font-size:15px;letter-spacing:2.6px}
.meta:before{content:"";width:31px;height:2px;background:#ffbe80}
h1{font-size:61px;line-height:1.04;letter-spacing:-.047em;margin:19px 0 21px;font-weight:730}
.lead{font-size:20px;line-height:1.53;max-width:436px;color:#dce4ed;margin:0}
.notes{display:flex;gap:9px;margin:27px 0 0;max-width:420px}
.notes>span{border:1px solid #71818e;border-radius:20px;padding:8px 13px;color:#f5f7fb;font-size:13px;font-weight:670;white-space:nowrap}
.notes>.office-grid{max-width:370px;flex:1}
.notes .tile{background:#465260;color:#fff;border:1px solid #73818e;gap:3px;padding:7px}
.notes .tile span{color:#d5dde5;font-size:11px;font-weight:700;letter-spacing:.1em}
.notes .tile-active{border-color:#ffbe80}
.disclaimer{position:absolute;bottom:33px;left:70px;margin:0;color:#d5dfe6;font-size:12px;letter-spacing:.11em;text-transform:uppercase;font-weight:750}
.phone{align-self:center;justify-self:start;margin-left:53px;width:345px;height:625px;padding:8px;background:#161c23;border:2px solid #7f8e9c;border-radius:33px;position:relative;box-shadow:0px 27px 64px #0f141db0,0 0 0 1px #232c38}
.screen{background:var(--paper);color:var(--ink);height:100%;position:relative;overflow:hidden;border-radius:24px}
.status{height:25px;padding:4px 14px 0;display:flex;align-items:center;justify-content:space-between;font-size:11px;font-weight:650;color:white;background:#363d47}
.status svg{width:51px;height:13px}
.status.dark{background:#f1f6f4;color:#173338}
.topbar{display:grid;grid-template-columns:36px 1fr auto;align-items:center;gap:9px;background:repeating-linear-gradient(0deg,#9aa9b313 0 1px,transparent 1px 4px),linear-gradient(120deg,#363d47,#55606b,#363d47);height:58px;color:#fff;padding:6px 12px}
.mark svg{width:35px;height:35px;display:block}.brand{color:#ffbe80;font-size:9px;font-weight:800;letter-spacing:1.2px}
.top-title{font-size:18px;line-height:1.2;font-weight:800;white-space:nowrap}
.update{font-size:12px;font-weight:800;color:#363d47;background:#ffbe80;border-radius:10px;padding:8px 10px}
.body{padding:10px 11px 0}.panel{background:#fff;border-radius:14px;padding:12px;margin-bottom:9px}
.capture small{color:#465260;font-size:10px;letter-spacing:.07em;font-weight:820}
h2,h3,p{margin:0}
.capture h2{font-size:23px;margin-top:3px;letter-spacing:-.025em}
.capture p,.office-home p{font-size:12px;color:#515b68;line-height:1.4;margin-top:4px}
.action{display:flex;align-items:center;gap:6px;background:#f0f3f6;border:1px solid #e6eaef;border-radius:11px;min-height:44px;padding:4px 6px;font-size:11px;line-height:1.15}
.action svg{width:32px;height:32px;flex:0 0 32px}.action-main{background:#465260;color:white;margin-top:10px;margin-bottom:7px;font-size:13px;gap:9px;padding-left:9px;border:none;min-height:45px}
.twocol{display:grid;grid-template-columns:1fr 1fr;gap:6px}.office-home h3{font-size:16px;line-height:1.2}
.office-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:5px;margin-top:6px}
.tile{border-radius:8px;background:#f0f3f6;display:grid;justify-items:center;align-content:center;min-height:61px;padding:3px;font-size:10px;color:#232831;white-space:nowrap}
.tile svg{width:32px;height:32px}
.device-note,.archive-sub{font-size:11px;line-height:1.4;color:#515b68;margin-top:8px}
.archive{font-size:17px;margin-top:11px}.archive-sub{margin-top:2px}
.navline{position:absolute;bottom:6px;width:31%;left:34.5%;height:4px;background:#232831;border-radius:999px;z-index:5;opacity:.86}
.editor{background:#f1f6f4;color:#173338;padding:9px 10px 15px;height:calc(100% - 25px)}
.editor h2{font-size:20px;margin:2px 0 8px;line-height:1.14}.preview{display:grid;place-items:center;background:#dce9e5;border-radius:12px;height:403px;padding:16px}
.page{background:#fff;border:1px solid #b1c6c1;box-shadow:0 6px 24px #52777225;width:100%;max-width:242px;height:350px;padding:19px 15px;position:relative;overflow:hidden;color:#16363a}
.paper-kicker{display:flex;justify-content:space-between;border-bottom:1px solid #dae9e4;padding-bottom:7px;font-size:8px;letter-spacing:.12em;font-weight:860;color:#176760}
.page h3{font-size:21px;margin:14px 0 2px}.page p{font-size:10px;color:#515b68;margin:0 0 19px}
.paper-rule{display:flex;justify-content:space-between;padding:8px 0;border-bottom:1px solid #dfe8e4;font-size:9px}
.paper-mark{position:absolute;color:#1f554f17;font:900 36px "Segoe UI",sans-serif;transform:rotate(-25deg);top:144px;left:45px;letter-spacing:.06em;pointer-events:none}
.sign-label{font-size:9px;font-weight:700;margin:26px 0 0}.hand{display:block;width:150px;height:38px;margin-top:1px}
.hint{font-size:10.4px;line-height:1.4;margin:8px 1px 8px;color:#173338}
.edit-group{display:grid;grid-template-columns:repeat(4,1fr);gap:4px}
.edit-group.end{grid-template-columns:repeat(3,1fr);margin-top:5px}
.edit-group>span,.edit-group>strong{display:grid;place-items:center;border:1px solid #c5dcd7;background:#f9fbfa;border-radius:7px;min-height:29px;font-size:10px;font-weight:700;text-align:center;padding:3px}
.edit-group>.active,.edit-group>strong{background:#daede7;color:#176760;border-color:#94bcb2}
.scrim{position:absolute;inset:25px 0 0;background:#18222c79}
.dialog{background:#f9f9fb;color:#232831;position:absolute;left:15px;right:15px;top:172px;box-shadow:0 6px 24px #10182254;border-radius:18px;padding:19px 0 10px}
.dialog h2{font-size:20px;padding:0 16px 13px;line-height:1.2;letter-spacing:-.018em}
.choice{padding:10px 16px;border-top:1px solid #e0e4ea;display:grid;gap:3px}
.choice>span{font-size:12px;font-weight:720}.choice small{color:#515b68;font-size:10px}
.dialog-end{text-align:right;font-size:12px;font-weight:720;padding:9px 16px 3px;color:#385364}
"""

def mock(card):
    return f'''<!doctype html><html lang="it"><meta charset="utf-8"><title>CartaScan — anteprima illustrativa</title><style>{style}</style>
    <main><section class="info"><div class="meta">{card['num']} · {card['section']}</div>
    <h1>{card['title']}</h1><p class="lead">{card['desc']}</p><div class="notes">{card['notes']}</div></section>
    <aside class="phone"><div class="screen">{status(card.get('light',False))}{card['frame']}<i class="navline"></i></div></aside>
    <p class="disclaimer">Cartascan · anteprima illustrativa · dati fittizi</p></main></html>'''

if __name__=='__main__':
    out.mkdir(parents=True,exist_ok=True)
    with sync_playwright() as pw:
        browser=pw.chromium.launch(executable_path=edge,headless=True,args=['--disable-background-networking'])
        page=browser.new_page(viewport={'width':1120,'height':680},device_scale_factor=1.5)
        for name, card in cards.items():
            page.set_content(mock(card),wait_until='load')
            assert page.locator('.disclaimer').inner_text().lower().endswith('dati fittizi')
            assert page.locator('svg').count() >= 3 if name!='editor.png' else page.locator('svg').count() >= 2
            assert page.evaluate('document.documentElement.scrollWidth===1120')
            page.screenshot(path=str(out/name),animations='disabled')
            print(f'{name}: {(out/name).stat().st_size} bytes')
        browser.close()
