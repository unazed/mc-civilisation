package dev.concord.sim.chains;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The processing chains page: one self-contained HTML page in the design document's look. A card
 * per raw good, goods and structure steps alternating along each path, the worth before and after
 * and the labour in one output split by kind of work. The page is written out whole; its script
 * only filters the cards.
 */
public final class ChainsPage {
    private static final int SHADES = 6;

    private ChainsPage() {
    }

    public static String html(Chains chains, String source) {
        StringBuilder cards = new StringBuilder();
        Set<String> groups = new LinkedHashSet<>();
        for (Chains.Chain c : chains.chains()) {
            groups.add(chains.group(c));
            card(cards, chains, c);
        }
        StringBuilder filters = new StringBuilder("<button type=\"button\" aria-pressed=\"true\" data-group=\"\">All</button>");
        for (String g : groups) {
            filters.append("<button type=\"button\" aria-pressed=\"false\" data-group=\"").append(esc(g)).append("\">").append(esc(g)).append("</button>");
        }
        int n = chains.chains().size();
        return TEMPLATE.replace("%META%", esc("generated from " + source + " · " + n + (n == 1 ? " chain" : " chains")))
                .replace("%FILTERS%", filters).replace("%CARDS%", cards);
    }

    private static void card(StringBuilder b, Chains chains, Chains.Chain c) {
        boolean planned = chains.planned(c), food = chains.food(c);
        Set<String> words = new LinkedHashSet<>();
        words.add(chains.name(c.raw()));
        Chains.Source src = chains.source(c.raw());
        if (src != null && src.structure() != null) words.add(src.structure());
        for (Chains.Path p : c.paths()) {
            for (Chains.Hop h : p.hops()) {
                words.add(h.step().structure());
                words.add(chains.name(h.good()));
            }
        }
        b.append("<section class=\"chain").append(planned ? " planned" : "").append("\" id=\"").append(esc(c.id())).append("\" data-group=\"")
                .append(esc(chains.group(c))).append("\" data-planned=\"").append(planned ? 1 : 0).append("\" data-text=\"")
                .append(esc(String.join(" ", words).toLowerCase(Locale.ROOT))).append("\">\n");
        for (int k = 0; k < c.paths().size(); k++) {
            Chains.Path p = c.paths().get(k);
            b.append("<div class=\"head\"><div class=\"title\">");
            if (k == 0) {
                b.append("<h2>").append(esc(chains.name(c.raw()))).append("</h2>");
                if (planned) b.append("<span class=\"tag\">Planned</span>");
            } else {
                b.append("<h3>").append(esc(chains.name(p.leaf()))).append("</h3>");
            }
            b.append("</div><div class=\"stats\">");
            List<Chains.Use> uses = k == 0 ? chains.usedBy(c) : List.of();
            if (!uses.isEmpty()) {
                b.append("<div class=\"uses\"><span class=\"k\">Used by</span>");
                Set<String> shown = new java.util.HashSet<>();
                for (Chains.Use u : uses) {
                    if (!shown.add(u.structure())) continue;
                    if (u.chain() == null) b.append("<span class=\"use\">").append(esc(u.structure())).append("</span>");
                    else b.append("<a class=\"use\" href=\"#").append(esc(u.chain())).append("\">").append(esc(u.structure())).append("</a>");
                }
                b.append("</div>");
            }
            String raw = lower(chains, c.raw()), leaf = lower(chains, p.leaf());
            if (food) stat(b, "Meals per " + raw, num(chains.meals(c.raw())) + " → " + num(p.yield() * chains.meals(p.leaf())));
            stat(b, "Labour in 1 " + leaf, hours(p.hours()));
            b.append("</div></div>\n<div class=\"flow\">");
            Chains.Step by = src == null ? chains.producer(c.raw()) : null;
            String from = src != null && src.structure() != null ? src.structure() + " · "
                    : by != null ? "from " + by.structure() + " · " : "";
            good(b, chains, c.raw(), from, food, false);
            for (int h = 0; h < p.hops().size(); h++) {
                Chains.Hop hop = p.hops().get(h);
                b.append(ARROW);
                step(b, chains, hop.step());
                b.append(ARROW);
                good(b, chains, hop.good(), "", food, h == p.hops().size() - 1);
            }
            b.append("</div>\n");
            split(b, leaf, p.labour());
        }
        b.append("</section>\n");
    }

    private static void stat(StringBuilder b, String label, String value) {
        b.append("<div class=\"stat\"><div class=\"k\">").append(esc(label)).append("</div><div class=\"v\">").append(esc(value)).append("</div></div>");
    }

    private static void good(StringBuilder b, Chains chains, String item, String from, boolean food, boolean last) {
        String worth = food ? meals(chains.meals(item)) : hours(chains.labour(item));
        b.append("<div class=\"good").append(last ? " out" : "").append(chains.planned(item) ? " planned" : "").append("\"><div class=\"n\">")
                .append(esc(chains.name(item))).append("</div><div class=\"m\">").append(esc(from + worth)).append("</div></div>");
    }

    private static void step(StringBuilder b, Chains chains, Chains.Step s) {
        b.append("<div class=\"step").append(s.planned() ? " planned" : "").append("\"><div class=\"s\">").append(esc(s.structure()))
                .append("</div><div class=\"r\">");
        for (int k = 0; k < s.inputs().size(); k++) {
            Chains.Amount a = s.inputs().get(k);
            String text = esc(count(a.count()) + " " + lower(chains, a.item()));
            if (k > 0) b.append(" + ");
            if (k == 0) b.append(text);
            else if (chains.chainOf(a.item()) == null) b.append("<span class=\"shared\">").append(text).append("</span>");
            else b.append("<a class=\"shared\" href=\"#").append(esc(chains.chainOf(a.item()))).append("\">").append(text).append("</a>");
        }
        b.append(" → ");
        List<String> made = new ArrayList<>();
        for (Chains.Amount a : s.outputs()) made.add(esc(count(a.count()) + " " + lower(chains, a.item())));
        b.append(String.join(" + ", made)).append("</div><div class=\"m\">").append(hours(s.hours() / s.made().count())).append(" each</div></div>");
    }

    private static void split(StringBuilder b, String leaf, Map<String, Double> labour) {
        StringBuilder bar = new StringBuilder(), key = new StringBuilder();
        List<String> said = new ArrayList<>();
        int k = 0;
        for (Map.Entry<String, Double> e : labour.entrySet()) {
            int shade = k++ % SHADES + 1;
            if (!(e.getValue() > 0)) continue;
            bar.append("<div class=\"p").append(shade).append("\" style=\"flex:").append(String.format(Locale.ROOT, "%.1f", e.getValue() * 1000)).append(" 1 0\"></div>");
            key.append("<span><i class=\"p").append(shade).append("\"></i>").append(esc(e.getKey() + " " + hours(e.getValue()))).append("</span>");
            said.add(e.getKey() + " " + hours(e.getValue()));
        }
        if (said.isEmpty()) return;
        b.append("<div class=\"split\"><div class=\"bar\" role=\"img\" aria-label=\"").append(esc("Labour in one " + leaf + ": " + String.join(", ", said)))
                .append("\">").append(bar).append("</div><div class=\"key\">").append(key).append("</div></div>\n");
    }

    private static String lower(Chains chains, String item) {
        return chains.name(item).toLowerCase(Locale.ROOT);
    }

    static String hours(double h) {
        return String.format(Locale.ROOT, "%.2f h", h);
    }

    static String meals(double m) {
        return num(m) + (Math.abs(m - 1) < 0.005 ? " meal" : " meals");
    }

    /** Up to two decimals, none it doesn't need. */
    static String num(double d) {
        String s = String.format(Locale.ROOT, "%.2f", d);
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.equals("-0") ? "0" : s;
    }

    /** An amount in a recipe: common fractions as one character, else up to three decimals. */
    static String count(double c) {
        String[] names = {"½", "⅓", "⅔", "¼", "¾", "⅛"};
        double[] values = {1 / 2.0, 1 / 3.0, 2 / 3.0, 1 / 4.0, 3 / 4.0, 1 / 8.0};
        for (int k = 0; k < values.length; k++) if (Math.abs(c - values[k]) < 1e-6) return names[k];
        String s = String.format(Locale.ROOT, "%.3f", c);
        return s.replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static final String ARROW = "<svg class=\"to\" aria-hidden=\"true\" width=\"16\" height=\"16\" viewBox=\"0 0 16 16\"><path d=\"M6 3l5 5-5 5\"/></svg>";

    private static final String TEMPLATE = """
            <!DOCTYPE html>
            <html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>Concord · Processing chains</title>
            <link rel="preconnect" href="https://fonts.googleapis.com">
            <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
            <link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=IBM+Plex+Mono:wght@400;500&family=IBM+Plex+Sans+Condensed:wght@600;700&family=IBM+Plex+Sans:wght@400;500;600&display=swap">
            <style>
            :root{--bg:#f3f5f4;--surface:#fff;--ink:#18211f;--muted:#5b6865;--line:#d6dddb;--accent:#0f6b5c;--accent-soft:#e1efeb;
            --shared:#8a4a1f;--shared-soft:#f6e9df;--out:#18211f;--out-ink:#f3f5f4;--out-worth:#9fd9cb;
            --p1:#0f6b5c;--p2:#6fb3a4;--p3:#b0602a;--p4:#e3b48f;--p5:#5b6865;--p6:#b9c4c1;
            --f-display:"IBM Plex Sans Condensed","Arial Narrow",sans-serif;--f-body:"IBM Plex Sans",system-ui,-apple-system,"Segoe UI",sans-serif;
            --f-mono:"IBM Plex Mono",ui-monospace,Menlo,Consolas,monospace;color-scheme:light}
            @media (prefers-color-scheme:dark){:root{--bg:#111816;--surface:#17201e;--ink:#e3ebe8;--muted:#97a6a2;--line:#2b3835;--accent:#4cc2a7;
            --accent-soft:#1b3530;--shared:#e39a62;--shared-soft:#3a2a1e;--out:#e3ebe8;--out-ink:#111816;--out-worth:#0f6b5c;
            --p1:#4cc2a7;--p2:#2f7a6a;--p3:#e39a62;--p4:#8a5a36;--p5:#97a6a2;--p6:#4a5653;color-scheme:dark}}
            *{box-sizing:border-box}[hidden]{display:none!important}
            body{margin:0;background:var(--bg);color:var(--ink);font:15px/1.45 var(--f-body);padding:40px 24px 48px}
            .wrap{max-width:1180px;margin:0 auto;display:flex;flex-direction:column;gap:20px}
            header{display:flex;flex-wrap:wrap;align-items:flex-end;justify-content:space-between;gap:12px 24px;border-bottom:2px solid var(--ink);padding-bottom:14px}
            .eyebrow{font:12px var(--f-mono);letter-spacing:.08em;text-transform:uppercase;color:var(--accent)}
            h1{font:700 38px/1.05 var(--f-display);margin:4px 0 0}
            .meta{font:12.5px var(--f-mono);color:var(--muted)}
            .tools,.groups,.find{display:flex;flex-wrap:wrap;align-items:center}
            .tools{justify-content:space-between;gap:12px 24px}.groups{gap:8px}.find{gap:12px 20px}
            button,input[type=search]{font:inherit;min-height:44px;border:1px solid var(--line);border-radius:6px;background:var(--surface);color:var(--ink)}
            button{padding:0 16px;cursor:pointer}button[aria-pressed=true]{background:var(--ink);border-color:var(--ink);color:var(--bg)}
            input[type=search]{width:260px;max-width:100%;padding:0 12px}
            label{display:flex;align-items:center;gap:8px;min-height:44px}input[type=checkbox]{width:18px;height:18px;accent-color:var(--accent)}
            :focus-visible{outline:2px solid var(--accent);outline-offset:2px}
            .chain{background:var(--surface);border:1px solid var(--line);border-radius:8px;padding:20px 24px;display:flex;flex-direction:column;gap:16px;scroll-margin-top:16px}
            .chain.planned,.good.planned,.step.planned{border:1px dashed var(--muted)}
            .head{display:flex;flex-wrap:wrap;align-items:flex-end;justify-content:space-between;gap:12px 28px}
            .head+.flow{margin-top:0}.split+.head{margin-top:8px;padding-top:20px;border-top:1px solid var(--line)}
            .title{display:flex;align-items:center;gap:12px}
            h2{font:700 26px/1.1 var(--f-display);margin:0}h3{font:600 19px/1.1 var(--f-display);margin:0}
            .k,.tag,.s{font:11.5px var(--f-mono);letter-spacing:.06em;text-transform:uppercase;color:var(--muted)}
            .tag{border:1px dashed var(--muted);border-radius:4px;padding:2px 6px}
            .stats{display:flex;flex-wrap:wrap;align-items:flex-end;gap:8px 32px}
            .v{font:600 22px/1.2 var(--f-display)}
            .uses{display:flex;flex-wrap:wrap;align-items:center;gap:8px}
            .use{padding:3px 8px;border-radius:4px;background:var(--accent-soft);color:var(--accent);text-decoration:none}
            .flow{display:flex;flex-wrap:wrap;align-items:stretch;gap:10px}
            .good,.step{padding:12px 14px;border-radius:8px;display:flex;flex-direction:column;gap:4px}
            .good{flex:0 0 auto;min-width:160px;max-width:100%;border:1px solid var(--line)}.good .m{white-space:nowrap}.step{flex:0 1 250px;background:var(--accent-soft);border:1px solid transparent}
            .step.planned{background:none}
            .good.out{background:var(--out);border-color:var(--out);color:var(--out-ink)}.good.out .m{color:var(--out-worth)}
            .good.out.planned{background:none;border:1px dashed var(--muted);color:inherit}.good.out.planned .m{color:var(--muted)}
            .n{font-weight:600}.m{font:12.5px var(--f-mono);color:var(--muted)}.s{color:var(--accent)}
            .shared{padding:1px 6px;border-radius:4px;background:var(--shared-soft);color:var(--shared);text-decoration:none;white-space:nowrap}
            .to{flex:0 0 auto;align-self:center;fill:none;stroke:var(--muted);stroke-width:1.5;stroke-linecap:round;stroke-linejoin:round}
            .split{display:flex;flex-direction:column;gap:6px}
            .bar{display:flex;gap:2px;height:10px;border-radius:5px;overflow:hidden}
            .key,.legend{display:flex;flex-wrap:wrap;gap:4px 20px;font:12.5px var(--f-mono);color:var(--muted)}
            .key i{display:inline-block;width:10px;height:10px;border-radius:2px;margin-right:6px}
            .p1{background:var(--p1)}.p2{background:var(--p2)}.p3{background:var(--p3)}.p4{background:var(--p4)}.p5{background:var(--p5)}.p6{background:var(--p6)}
            .legend{align-items:center;gap:8px 24px}.legend span{display:flex;align-items:center;gap:8px}
            .legend i{width:22px;height:14px;border-radius:3px;border:1px solid var(--muted)}
            .legend .l-step{background:var(--accent-soft);border-color:var(--accent)}.legend .l-out{background:var(--out);border-color:var(--out)}
            .legend .l-plan{border-style:dashed}.legend .l-shared{background:var(--shared-soft);border-color:var(--shared)}
            </style></head><body><div class="wrap">
            <header><div><div class="eyebrow">Concord · Reference</div><h1>Processing chains</h1></div><div class="meta">%META%</div></header>
            <div class="tools"><div class="groups" id="groups">%FILTERS%</div>
            <div class="find"><label><input type="checkbox" id="planned" checked>Planned</label>
            <input type="search" id="find" aria-label="Find a good or structure" placeholder="Find a good or structure"></div></div>
            %CARDS%<div class="meta" id="none" hidden>No chains match.</div>
            <div class="legend"><span><i></i>good</span><span><i class="l-step"></i>structure step</span><span><i class="l-out"></i>final output</span>
            <span><i class="l-plan"></i>planned</span><span><i class="l-shared"></i>shared input, links to its chain</span></div>
            </div>
            <script>
            (function(){
              var cards=[].slice.call(document.querySelectorAll('.chain')),buttons=[].slice.call(document.querySelectorAll('#groups button'));
              var find=document.getElementById('find'),planned=document.getElementById('planned'),none=document.getElementById('none'),group='';
              function apply(){
                var q=find.value.trim().toLowerCase(),shown=0;
                cards.forEach(function(c){
                  c.hidden=(group&&c.dataset.group!==group)||(!planned.checked&&c.dataset.planned==='1')||(q&&c.dataset.text.indexOf(q)<0);
                  if(!c.hidden)shown++;
                });
                none.hidden=shown>0;
              }
              buttons.forEach(function(b){b.addEventListener('click',function(){
                group=b.dataset.group;
                buttons.forEach(function(o){o.setAttribute('aria-pressed',o===b?'true':'false');});
                apply();
              });});
              find.addEventListener('input',apply);planned.addEventListener('change',apply);
            })();
            </script>
            </body></html>
            """;
}
