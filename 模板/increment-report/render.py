#!/usr/bin/env python3
"""增量报账卡渲染 v3：读 JSON 数据，输出图文卡 HTML 片段（供 widget.create_html_widget 使用）。
版式：大数字标题区 + 树目录排版（目录增减按真实目录树画，├ └ │ 引导线，增减数字右对齐带色）。"""
import json, sys, html

# 颜色规则（2026-11-27 ken 定）：按类别与增减定色
# 生产：增红 减绿；测试：增黄（琥珀） 减蓝灰；其他（例子/文档等）：增紫 减蓝灰；总量/未分类用正文色
COLORS = {
    ("prod", "+"): "#e5484d",
    ("prod", "-"): "#30a46c",
    ("test", "+"): "#d9930d",
    ("test", "-"): "#64748b",
    ("other", "+"): "#8e4ec6",
    ("other", "-"): "#64748b",
}

def _esc(s):
    """转义并把中文括号统一成英文括号（ken 定：卡内不用中文括号）。"""
    return html.escape(str(s).replace("（", "(").replace("）", ")"))

def fmt_color(v, cat=None):
    sign = "+" if v.startswith("+") else ("-" if (v.startswith("-") or v.startswith("−")) else "")
    return COLORS.get((cat, sign), "var(--hatch-widget-text)")

TREE_STYLE = '''<style>
.inc-kids{position:relative;margin-left:7px;padding-left:16px}
.inc-kids::before{content:'';position:absolute;left:0;top:0;bottom:0;border-left:1.5px solid var(--hatch-widget-border)}
.inc-node{position:relative;padding:2px 0}
.inc-node::before{content:'';position:absolute;left:-16px;top:13px;width:13px;border-top:1.5px solid var(--hatch-widget-border)}
.inc-kids>.inc-node:last-child::after{content:'';position:absolute;left:-17px;top:14px;bottom:0;width:4px;background:var(--hatch-widget-surface-muted)}
</style>'''

def _val_style(depth):
    """右侧数值按层级几何递减 (2026-12-07 ken 定, 采纳几何方案; 同日 ken 纠正第三层要更小, 改陡):
    以根节点 16px 为系数 1, 每深一层 x0.85 (16, 13.6, 11.6, 9.8...), 下限 9.5px 不再变小;
    字重同步递减: 根 800, 第1层 700, 第2层 600, 第3层起 500。颜色不随层级变淡, 左侧名字与说明小字不参与递减。"""
    size = max(9.5, 16 * (0.85 ** depth))
    size_s = f"{size:.1f}".rstrip("0").rstrip(".")
    weight = 800 if depth == 0 else 700 if depth == 1 else 600 if depth == 2 else 500
    return size_s, weight

def render_tree(node, is_root=False, depth=0):
    esc = _esc
    name = esc(node["name"])
    val = node.get("bytes", "")
    note = node.get("note", "")
    # wrong 字段（2026-12-05 ken 定）：节点有错才动态标出——名字旁加红色「不对」标、名字变红，
    # wrong 是字符串时另起一行红字写明不对在哪；没有 wrong 字段（或为空）时什么都不标，版面与原来一致。
    # ok 字段（2026-12-05 ken 续定）：与 wrong 对称——节点经核验成功/正确时才标，ok 是字符串时
    # 加绿色「成功」标、另起一行绿字写明成功在哪；没有 ok 时不标。wrong 与 ok 同时存在时以 wrong 为准。
    wrong = node.get("wrong", "")
    ok = node.get("ok", "") if not wrong else ""
    wrong_badge = ('<span style="flex:none;font-size:10px;font-weight:700;color:#fff;background:#e5484d;'
                   'border-radius:999px;padding:1px 7px;margin-left:6px">不对</span>') if wrong else (
                   '<span style="flex:none;font-size:10px;font-weight:700;color:#fff;background:#30a46c;'
                   'border-radius:999px;padding:1px 7px;margin-left:6px">成功</span>') if ok else ""
    name_color = "#e5484d" if wrong else ("#30a46c" if ok else "var(--hatch-widget-text)")
    val_size, val_weight = _val_style(depth if not is_root else 0)
    if is_root:
        row = f'''<div style="display:flex;align-items:baseline;gap:8px">
      <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="var(--hatch-widget-accent)" stroke-width="2" stroke-linecap="round"><path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/></svg>
      <span style="font-size:14px;font-weight:700;color:{name_color};flex:1 1 auto;min-width:0;overflow-wrap:anywhere">{name}</span>{wrong_badge}
      <span style="margin-left:auto;font-size:{val_size}px;font-weight:{val_weight};color:{fmt_color(val, node.get("cat"))};white-space:nowrap;flex:none">{esc(val)}</span>
    </div>'''
    else:
        row = f'''<div style="display:flex;align-items:baseline;min-width:0">
      <span style="font-size:12.5px;color:{name_color};flex:1 1 auto;min-width:0;overflow-wrap:anywhere">{name}</span>{wrong_badge}
      <span style="margin-left:auto;font-size:{val_size}px;font-weight:{val_weight};color:{fmt_color(val, node.get("cat"))};white-space:nowrap;padding-left:8px;flex:none">{esc(val)}</span>
    </div>'''
    note_line = f'<div style="font-size:6px;color:var(--hatch-widget-muted);margin-top:1px">{esc(note)}</div>' if note else ""
    if isinstance(wrong, str) and wrong:
        note_line = f'<div style="font-size:10px;font-weight:600;color:#e5484d;margin-top:1px">不对: {esc(wrong)}</div>' + note_line
    elif isinstance(ok, str) and ok:
        note_line = f'<div style="font-size:10px;font-weight:600;color:#30a46c;margin-top:1px">成功: {esc(ok)}</div>' + note_line
    children = node.get("children", [])
    kids = ""
    if children:
        inner = "".join(render_tree(ch, depth=depth + 1) for ch in children)
        kids = f'<div class="inc-kids">{inner}</div>'
    if is_root:
        return row + note_line + kids
    return f'<div class="inc-node">{row}{note_line}{kids}</div>'

def render_grid(items):
    """网格模块：按数据量适配列数——4 项及以内用 2 列（2x2），5-9 项用 3 列（3x3），更多仍 3 列顺排。"""
    esc = _esc
    n = len(items)
    if n == 0:
        return ""
    cols = 2 if n <= 4 else 3
    cells = []
    for it in items:
        color = fmt_color(it.get("value", ""), it.get("cat"))
        sub = f'<div style="font-size:11px;color:var(--hatch-widget-muted);margin-top:1px">{esc(it["sub"])}</div>' if it.get("sub") else ""
        cells.append(f'''<div style="box-sizing:border-box;min-width:0;overflow:hidden;background:var(--hatch-widget-surface-muted);border-radius:10px;padding:9px 10px">
      <div style="font-size:11px;color:var(--hatch-widget-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">{esc(it["label"])}</div>
      <div style="font-size:14px;font-weight:800;color:{color};white-space:nowrap">{esc(it["value"])}</div>{sub}
    </div>''')
    return f'''<div style="display:grid;grid-template-columns:repeat({cols},minmax(0,1fr));gap:8px;margin-top:12px;width:100%">{''.join(cells)}</div>'''

def render_tabs(tabs):
    """标签切换：纯 CSS 单选实现，不用脚本（卡片内脚本不执行）。"""
    esc = _esc
    n = len(tabs)
    rules = [".inc-radio{position:absolute;opacity:0;pointer-events:none}",
             ".inc-tab-sec{display:none}",
             ".inc-tab-lbl{box-sizing:border-box;border:1px solid var(--hatch-widget-border);background:var(--hatch-widget-surface-muted);color:var(--hatch-widget-text);border-radius:999px;padding:5px 12px;font-size:12.5px;cursor:pointer;white-space:nowrap}"]
    for i in range(n):
        rules.append(f"#inctab-{i}:checked ~ .inc-body .inc-sec-{i}{{display:block}}")
        rules.append(f"#inctab-{i}:checked ~ .inc-bar .inc-lbl-{i}{{background:var(--hatch-widget-accent);color:var(--hatch-widget-on-accent);border-color:var(--hatch-widget-accent);font-weight:700}}")
    style = "<style>" + "".join(rules) + "</style>"
    inputs = "".join(
        f'<input type="radio" class="inc-radio" name="inctab" id="inctab-{i}"{" checked" if i == n - 1 else ""}>'
        for i in range(n))
    labels = "".join(
        f'<label class="inc-tab-lbl inc-lbl-{i}" for="inctab-{i}">{esc(t.get("label", ""))}</label>'
        for i, t in enumerate(tabs))
    secs = "".join(
        f'<div class="inc-tab-sec inc-sec-{i}">{render_body(t)}</div>'
        for i, t in enumerate(tabs))
    html = (f'<div>{inputs}<div class="inc-bar" style="display:flex;gap:6px;flex-wrap:wrap;margin-top:12px">{labels}</div>'
            f'<div class="inc-body" style="margin-top:10px">{secs}</div></div>')
    return style, html

def _char_w(ch):
    o = ord(ch)
    if o >= 0x2E80 or 0x1100 <= o <= 0x11FF or 0xF900 <= o <= 0xFAFF or 0xFF00 <= o <= 0xFF60:
        return 1.0
    if ch == " ":
        return 0.4
    return 0.55

def wrap_note(text, budget=24.0):
    """把备注按字宽预算预断行：先切成词元（汉字逐字、英文/数字整词、标点跟前一个词元），
    再逐词元累加到接近预算时断行。不依赖客户端换行算法，英文单词不会被劈开。"""
    import re
    toks = re.findall(r"[A-Za-z0-9_.+%/-]+|\s+|.", str(text))
    merged = []
    for t in toks:
        if merged and (t.isspace() or re.fullmatch(r"[，。；、：！？）)】」]", t)):
            merged[-1] += t
        else:
            merged.append(t)
    lines, cur, w = [], "", 0.0
    for t in merged:
        tw = sum(_char_w(c) for c in t)
        if cur and w + tw > budget:
            lines.append(cur.rstrip())
            cur, w = "", 0.0
            t = t.lstrip()
            tw = sum(_char_w(c) for c in t)
        cur += t
        w += tw
    if cur.strip():
        lines.append(cur.rstrip())
    return lines

def render_body(d):
    esc = _esc
    tree_html = ""
    if isinstance(d.get("tree"), list):
        tree_html = "".join(
            f'''<div style="background:var(--hatch-widget-surface-muted);border-radius:10px;padding:10px 12px;margin-top:10px;overflow:hidden">{render_tree(t, is_root=True)}</div>'''
            for t in d["tree"])
    elif d.get("tree"):
        tree_html = f'''<div style="background:var(--hatch-widget-surface-muted);border-radius:10px;padding:10px 12px;margin-top:10px;overflow:hidden">{render_tree(d["tree"], is_root=True)}</div>'''
    def spread_line(line):
        parts = []
        for ch in line:
            if ch == " ":
                parts.append('<span style="width:.35em;flex:none"></span>')
            else:
                parts.append(f'<span style="flex:none">{esc(ch)}</span>')
        return ('<div style="display:flex;justify-content:space-between">'
                + "".join(parts) + '</div>')
    def note_html(n):
        ls = wrap_note(n)
        body = "".join(spread_line(x) for x in ls[:-1])
        if ls:
            body += f'<div>{esc(ls[-1])}</div>'
        return (f'<div style="display:flex;gap:4px;font-size:12px;color:var(--hatch-widget-muted);line-height:1.7">'
                f'<span style="flex:none">·</span><span style="flex:1;min-width:0">{body}</span></div>')
    notes_html = "".join(note_html(n) for n in d.get("notes", []))
    return f'''<div style="font-size:12px;color:var(--hatch-widget-muted)">{esc(d.get("scope", ""))}</div>
  <div style="margin:12px 0 2px">
    <div style="font-size:12px;color:var(--hatch-widget-muted)">{esc(d.get("headline_label", ""))}</div>
    <div style="display:flex;align-items:baseline;gap:10px;flex-wrap:wrap">
      <span style="font-size:32px;font-weight:800;color:{fmt_color(d.get("headline_value", ""), d.get("headline_cat", "prod"))};white-space:nowrap">{esc(d.get("headline_value", ""))}</span>
      <span style="font-size:12px;color:var(--hatch-widget-muted)">{esc(d.get("headline_note", ""))}</span>
    </div>
  </div>
  {render_grid(d.get("grid", []))}
  {tree_html}
  <div style="margin-top:14px">{notes_html}</div>'''

def main():
    data = json.load(open(sys.argv[1], encoding="utf-8"))
    out_path = sys.argv[2] if len(sys.argv) > 2 else "/tmp/increment-card.html"
    esc = _esc
    tabs = data.get("tabs")
    if tabs:
        tab_style, body = render_tabs(tabs)
        style = TREE_STYLE + tab_style
    else:
        body = render_body(data)
        style = TREE_STYLE
    doc = f'''{style}<div style="box-sizing:border-box;font-family:inherit;padding:16px;background:var(--hatch-widget-surface);border:1px solid var(--hatch-widget-border);border-radius:14px;width:100%;max-width:520px;overflow:hidden">
  <div style="display:flex;align-items:center;gap:8px">
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="var(--hatch-widget-accent)" stroke-width="2" stroke-linecap="round"><path d="M4 20V10"/><path d="M10 20V4"/><path d="M16 20v-7"/><path d="M22 20H2"/></svg>
    <span style="font-size:15px;font-weight:700;color:var(--hatch-widget-text)">{esc(data["title"])}</span>
  </div>
  {body}
</div>'''
    open(out_path, "w", encoding="utf-8").write(doc)
    print(out_path)

if __name__ == "__main__":
    main()
