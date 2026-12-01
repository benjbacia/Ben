import sys, json
from playwright.sync_api import sync_playwright
script = open(sys.argv[1]).read()
article = "<article>" + "<p>Lorem ipsum dolor sit amet, consectetur adipiscing elit. </p>" * 60 + "</article>"
def page(body, extra_css=""):
    return f"<html><head><style>body{{margin:0;font:16px sans-serif}} {extra_css}</style></head><body>{body}</body></html>"
cases = {
 "bottom subscribe bar": (page(f'<header style="position:sticky;top:0;background:#fff"><a href="/">Logo</a></header>{article}<div id="t" style="position:fixed;bottom:0;left:0;right:0;height:80px;background:#222;color:#fff">Subscribe for $1/week. Unlimited digital access. <button>Subscribe</button></div>'), "hide"),
 "free articles toast": (page(f'{article}<div id="t" style="position:fixed;right:10px;bottom:10px;width:220px;height:90px;background:#ffe">You have 2 free articles left this month. <a href="/s">Sign in</a></div>'), "hide"),
 "newsletter popup (small modal)": (page(f'{article}<div id="t" role="dialog" style="position:fixed;top:30%;left:10%;width:80%;height:220px;background:#fff;border:1px solid">Sign up for our newsletter! <input placeholder=email><button>Join</button></div>'), "hide"),
 "spanish banner": (page(f'{article}<div id="t" style="position:fixed;bottom:0;width:100%;height:70px">Suscríbete y lee sin límites</div>'), "hide"),
 "site header with nav and Subscribe button": (page(f'<header id="t" style="position:sticky;top:0;height:60px;background:#fff"><nav><a href=/a>World</a><a href=/b>US</a><a href=/c>Tech</a></nav><a href=/s>Subscribe</a></header>{article}'), "keep"),
 "sticky bar with many links": (page(f'<div id="t" style="position:fixed;top:0;width:100%;height:50px"><a href=1>A</a><a href=2>B</a><a href=3>C</a><a href=4>D</a><a href=5>E</a> Subscribe</div>{article}'), "keep"),
 "full-screen paywall overlay": (page(f'{article}<div id="t" style="position:fixed;inset:0;background:rgba(255,255,255,.95)">Subscribe to continue reading. Already a subscriber? Sign in.</div>'), "keep"),
 "large paywall bottom sheet (60%)": (page(f'{article}<div id="t" style="position:fixed;bottom:0;width:100%;height:60vh;background:#fff">Subscribe to keep reading — $1 per week</div>'), "keep"),
 "scroll-locked page with small bar": (page(f'{article}<div id="t" style="position:fixed;bottom:0;width:100%;height:70px">Subscribe now for unlimited access</div>', "html,body{overflow:hidden}"), "keep"),
 "inline subscribe box (not fixed)": (page(f'{article}<div id="t" style="padding:20px;border:1px solid">Subscribe to our newsletter for daily updates</div>'), "keep"),
 "cookie bar": (page(f'{article}<div id="t" style="position:fixed;bottom:0;width:100%;height:70px">We use cookies to improve your experience. <button>Accept</button></div>'), "keep"),
 "back-to-top button": (page(f'{article}<button id="t" style="position:fixed;right:10px;bottom:10px;width:50px;height:50px">Top</button>'), "keep"),
}
results = []
with sync_playwright() as p:
    b = p.chromium.launch()
    ctx = b.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2, is_mobile=True)
    for name, (html, want) in cases.items():
        pg = ctx.new_page(); pg.set_content(html); pg.evaluate(script)
        pg.evaluate("window.__benBanners.enable()"); pg.wait_for_timeout(100)
        pg.evaluate("window.__benBanners.scanNow()")
        hidden = pg.evaluate("getComputedStyle(document.getElementById('t')).display === 'none'")
        got = "hide" if hidden else "keep"
        results.append((name, want, got, "ok" if want == got else "FAIL"))
        pg.close()
    # delayed banner + disable restores
    pg = ctx.new_page(); pg.set_content(page(article)); pg.evaluate(script); pg.evaluate("window.__benBanners.enable()")
    pg.evaluate("""setTimeout(() => { const d = document.createElement('div'); d.id='late'; d.style.cssText='position:fixed;bottom:0;width:100%;height:80px'; d.textContent='Become a member: start your free trial'; document.body.appendChild(d); }, 600)""")
    pg.wait_for_timeout(1300)
    late = pg.evaluate("getComputedStyle(document.getElementById('late')).display === 'none'")
    results.append(("banner added 0.6s after load", "hide", "hide" if late else "keep", "ok" if late else "FAIL"))
    pg.evaluate("window.__benBanners.disable()")
    back = pg.evaluate("getComputedStyle(document.getElementById('late')).display !== 'none'")
    results.append(("turning it off shows it again", "show", "show" if back else "hidden", "ok" if back else "FAIL"))
    b.close()
for r in results: print(f"{r[3]:4}  {r[0]}: want {r[1]}, got {r[2]}")
print(sum(r[3]=='ok' for r in results), "/", len(results))
