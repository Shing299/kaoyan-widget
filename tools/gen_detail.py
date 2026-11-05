#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
从 ECDICT（MIT，https://github.com/skywind3000/ECDICT）提取「详细释义」，
生成 App 内置的 assets/detail.jsonl。

用法：
    python3 tools/gen_detail.py ecdict.csv assets/words.txt assets/detail.jsonl

输出格式（每行一个 JSON，按词头小写排序）：
    {"w":"abandon","en":"n. ...；v. ...","cn":"vt. 放弃, 抛弃"}

原则：
  · 中文释义**以词库原释义为准**（更贴考研），ECDICT 中文只作补充；
  · 英文释义最多留 4 条义项，丢掉 [经]/[化]/[医]/[网络] 这类领域标记行
    （对考研没用，TTS 念出来还是噪音）；
  · 只保留词库里真实存在的词头，其余一律不打包。
"""
import csv
import json
import os
import re
import sys

csv.field_size_limit(10 ** 7)


def load_words(path):
    """读词库，返回 [(headword, 考研释义)]，保持文件顺序。"""
    out = []
    with open(path, encoding='utf-8') as f:
        for raw in f:
            line = raw.strip()
            if not line or line.startswith('#'):
                continue
            i = 0
            n = len(line)
            while i < n and not (line[i].isspace() or line[i] in ',;\t'):
                i += 1
            word = line[:i]
            rest = line[i:].strip()
            if rest.startswith(',') or rest.startswith(';'):
                rest = rest[1:].strip()
            if rest.startswith('['):
                e = rest.find(']')
                if e > 0:
                    rest = rest[e + 1:].strip()
            out.append((word, rest))
    return out


def clean(text, maxn):
    """
    按换行切义项，丢掉领域标记行，最多留 maxn 条，用「；」连接。

    注意：ECDICT 的 CSV 里换行是**字面量的两个字符 `\\n`**，不是真换行
    （真换行已经被 csv 模块吃成字段内的换行符了）。两种都要切，
    否则一条释义会带着一堆 `\\n` 原样进 JSON，界面上显示成乱码。
    """
    if not text:
        return ''
    parts = [p.strip() for p in re.split(r'\r\n|\r|\n|\\n', text) if p.strip()]
    parts = [p for p in parts if not p.startswith('[')]
    return '；'.join(parts[:maxn])


def main():
    if len(sys.argv) < 4:
        print(__doc__)
        return 2
    csv_path, words_path, out_path = sys.argv[1], sys.argv[2], sys.argv[3]

    words = load_words(words_path)
    want = {}
    for w, mean in words:
        want[w.lower()] = mean
    print('词库 %d 行，唯一词头 %d' % (len(words), len(want)))

    found = {}
    with open(csv_path, encoding='utf-8', errors='replace') as f:
        for row in csv.DictReader(f):
            key = (row.get('word') or '').strip().lower()
            if key not in want or key in found:
                continue
            found[key] = row

    lines = []
    miss = []
    for key in sorted(want):
        row = found.get(key) or {}
        en = clean(row.get('definition'), 4)
        cn_dict = clean(row.get('translation'), 4)
        kao = want[key]
        # 词库释义优先；没有时退回 ECDICT
        cn = kao if kao else cn_dict
        if not en and not cn:
            miss.append(key)
            continue
        rec = {'w': key, 'en': en, 'cn': cn}
        lines.append(json.dumps(rec, ensure_ascii=False, separators=(',', ':')))

    parent = os.path.dirname(out_path)
    if parent:
        os.makedirs(parent, exist_ok=True)
    with open(out_path, 'w', encoding='utf-8') as f:
        f.write('\n'.join(lines))
        f.write('\n')

    size = os.path.getsize(out_path)
    print('写入 %d 条 -> %s（%.2f MB）' % (len(lines), out_path, size / 1024 / 1024))
    print('ECDICT 命中 %d / %d' % (len(found), len(want)))
    if miss:
        print('一条释义都没有的（%d）：%s' % (len(miss), ', '.join(miss[:10])))
    return 0


if __name__ == '__main__':
    sys.exit(main())
