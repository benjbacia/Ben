import sys, json
from playwright.sync_api import sync_playwright
script = open(sys.argv[1]).read()
stub = """
window.__sent = [];
window.browser = { runtime: { connectNative: () => {
  const listeners = [];
  window.__deliver = m => listeners.forEach(l => l(m));
  return { postMessage: m => window.__sent.push(m), onMessage: { addListener: l => listeners.push(l) }, onDisconnect: { addListener: () => {} } };
}}};
"""
html = """<html><head></head><body>
<div class="header css-1x2y3z"><nav id="topnav"><a href="#">Home</a></nav></div>
<main><article class="post"><p>One</p><p>Two</p></article><aside class="ad-slot sidebar">AD</aside><div><span>x</span></div><div><span>y</span></div></main>
</body></html>"""
with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page()
    pg.set_content(html)
    pg.evaluate(stub)
    pg.evaluate(script)
    out = {}
    out["first_msg"] = pg.evaluate("window.__sent[0]")
    pg.evaluate("window.__deliver({type:'css', css:'aside{color:red}'})")
    out["style"] = pg.evaluate("document.getElementById('ben-boost-style').textContent")
    pg.evaluate("window.__deliver({type:'zap'})")
    results = []
    for sel in ["aside.ad-slot", "article p:nth-of-type(2)", "main > div:nth-of-type(2) span", "#topnav a"]:
        el = pg.query_selector(sel)
        box = el.bounding_box()
        pg.mouse.click(box["x"]+2, box["y"]+2)
        msg = pg.evaluate("window.__sent[window.__sent.length-1]")
        # restore visibility to check selector matches the clicked element uniquely
        ok = pg.evaluate("""([s, m]) => { const el = document.querySelector(s); el.style.removeProperty('display'); const found = document.querySelectorAll(m); return found.length === 1 && found[0] === el; }""", [sel, msg["selector"]])
        results.append((sel, msg["selector"], ok))
    out["zaps"] = results
    pg.click("text=Done")
    out["banner_gone"] = pg.evaluate("!document.body.innerText.includes('Tap elements')")
    print(json.dumps(out, indent=1))
    b.close()
