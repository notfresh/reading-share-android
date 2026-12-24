#!/usr/bin/env python3
"""把 reading-share 的 impressive-bugs 复盘 md 转成单文件 HTML（可在线阅读）。

用法: python3 md2html.py <input.md> <output.html>
"""
import html
import pathlib
import re
import sys


def inline(text: str) -> str:
    """行内 markdown: `code` / **bold** / *italic*。

    注意顺序: **bold 可能包住 `code`**(如 **修复版本: `16ab682`**),
    所以先用占位符把 code 摘出来,处理完 bold/italic 再放回去 ——
    否则 bold 会被 code 的切分打断,星号会原样露出来。
    """
    codes = []

    def stash(m):
        codes.append(m.group(1))
        return f"\x00{len(codes) - 1}\x00"

    work = re.sub(r"`([^`]+)`", stash, text)

    work = html.escape(work)
    work = re.sub(r"\*\*([^*]+)\*\*", r"<strong>\1</strong>", work)
    work = re.sub(r"(?<!\*)\*([^*\n]+)\*(?!\*)", r"<em>\1</em>", work)

    def restore(m):
        return "<code>" + html.escape(codes[int(m.group(1))]) + "</code>"

    return re.sub(r"\x00(\d+)\x00", restore, work)


def convert(md: str) -> str:
    lines = md.split("\n")
    out = []
    in_code = False
    in_table = False
    table_rows = []

    def flush_table():
        nonlocal table_rows, in_table
        if not table_rows:
            in_table = False
            return
        head, *body = table_rows
        cells = [r.strip() for r in head.strip("|").split("|")]
        out.append("<table><thead><tr>"
                   + "".join(f"<th>{inline(c)}</th>" for c in cells)
                   + "</tr></thead><tbody>")
        for row in body:
            cs = [r.strip() for r in row.strip("|").split("|")]
            out.append("<tr>" + "".join(f"<td>{inline(c)}</td>" for c in cs) + "</tr>")
        out.append("</tbody></table>")
        table_rows = []
        in_table = False

    for ln in lines:
        # 代码块
        if ln.strip().startswith("```"):
            if in_code:
                out.append("</code></pre>")
            else:
                out.append("<pre><code>")
            in_code = not in_code
            continue
        if in_code:
            out.append(html.escape(ln))
            continue

        # 表格行
        if ln.strip().startswith("|"):
            in_table = True
            # 分隔行 (|---|---|) 不进数据
            if not re.match(r"^\s*\|[\s:|-]+\|\s*$", ln):
                table_rows.append(ln)
            continue
        if in_table:
            flush_table()

        # 标题
        m = re.match(r"^(#{1,6})\s+(.*)$", ln)
        if m:
            lvl = len(m.group(1))
            out.append(f"<h{lvl}>{inline(m.group(2))}</h{lvl}>")
            continue

        # 分隔线
        if re.match(r"^\s*(-{3,}|\*{3,})\s*$", ln):
            out.append("<hr>")
            continue

        # 有序列表
        m = re.match(r"^(\s*)(\d+)\.\s+(.*)$", ln)
        if m:
            out.append(f'<li data-ol="1">{inline(m.group(3))}</li>')
            continue

        # 无序列表
        m = re.match(r"^(\s*)[-*]\s+(.*)$", ln)
        if m:
            out.append(f'<li data-ol="0">{inline(m.group(2))}</li>')
            continue

        # 空行
        if not ln.strip():
            out.append("")
            continue

        out.append(f"<p>{inline(ln)}</p>")

    if in_table:
        flush_table()
    if in_code:
        out.append("</code></pre>")

    # 连续 <li> 包成 <ul> / <ol>(用 data-ol 区分)
    html_out = []
    open_tag = None
    for piece in out:
        m = re.match(r'<li data-ol="(\d)">', piece)
        if m:
            want = "ol" if m.group(1) == "1" else "ul"
            if open_tag != want:
                if open_tag:
                    html_out.append(f"</{open_tag}>")
                html_out.append(f"<{want}>")
                open_tag = want
            html_out.append(piece)
            continue
        if open_tag:
            html_out.append(f"</{open_tag}>")
            open_tag = None
        html_out.append(piece)
    if open_tag:
        html_out.append(f"</{open_tag}>")

    return "\n".join(html_out)


PAGE = """<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>{title}</title>
<style>
:root{{--fg:#1a1a1a;--mut:#666;--line:#e5e5e5;--accent:#c0392b;--bg:#fff;--code-bg:#f6f8fa}}
@media(prefers-color-scheme:dark){{:root{{--fg:#e6e6e6;--mut:#9aa0a6;--line:#333;--accent:#ff6b5b;--bg:#16181c;--code-bg:#1e2128}}}}
*{{box-sizing:border-box}}
body{{margin:0;padding:32px 20px 80px;background:var(--bg);color:var(--fg);
 font:16px/1.75 -apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC","Hiragino Sans GB","Microsoft YaHei",sans-serif}}
.wrap{{max-width:820px;margin:0 auto}}
h1{{font-size:26px;line-height:1.35;margin:0 0 24px;padding-bottom:14px;border-bottom:2px solid var(--line)}}
h2{{font-size:19px;margin:34px 0 12px;padding-left:11px;border-left:4px solid var(--accent)}}
p{{margin:12px 0}}
code{{background:var(--code-bg);padding:2px 6px;border-radius:4px;font-size:13.5px;
 font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace}}
pre{{background:var(--code-bg);padding:14px 16px;border-radius:8px;overflow-x:auto;font-size:13px;line-height:1.6;
 border:1px solid var(--line);margin:14px 0}}
pre code{{background:none;padding:0;font-size:13px;white-space:pre}}
table{{border-collapse:collapse;width:100%;margin:16px 0;font-size:14.5px;display:block;overflow-x:auto}}
th,td{{border:1px solid var(--line);padding:9px 12px;text-align:left}}
th{{background:var(--code-bg);font-weight:600;white-space:nowrap}}
strong{{color:var(--accent)}}
ul{{padding-left:22px}}li{{margin:7px 0}}
hr{{border:0;border-top:1px solid var(--line);margin:30px 0}}
.meta{{color:var(--mut);font-size:13.5px;margin-top:36px;padding-top:14px;border-top:1px solid var(--line)}}
</style></head><body><div class="wrap">
{body}
<div class="meta">reading-share-android · impressive-bugs · 修复版本 2.8.10 (versionCode 105)</div>
</div></body></html>"""


def main():
    src = pathlib.Path(sys.argv[1])
    dst = pathlib.Path(sys.argv[2])
    md = src.read_text(encoding="utf-8")
    title = re.search(r"^#\s+(.*)$", md, flags=re.M)
    page = PAGE.format(title=html.escape(title.group(1) if title else src.stem),
                       body=convert(md))
    dst.write_text(page, encoding="utf-8")
    print(f"{dst} bytes={len(page.encode('utf-8'))}")


if __name__ == "__main__":
    main()
