#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
一次性迁移脚本：fxgl3d -> zonem

作用范围（默认脚本所在目录，可用 --root 修改）：
  1. 文本文件内容替换（pom.xml、Java、SQL、YML、kotlin 、Dockerfile、Markdown 等全部文本文件）
  2. 文件名与目录名重命名：
       fxgl3d-api/            -> zonem-api/
       com/bingbaihanji/fxgl3d/   -> com/fxgl3d/zonem/
       fxgl3dxx.java          -> zonemXxx.java
       fxgl3d_boot.sql       -> zonem_boot.sql

替换规则按下列顺序依次执行（长词在前，避免 fxgl3d 被 fxgl3d 规则误伤成 zonemx）：
  fxgl3d      -> zonem       模块名 / artifactId：fxgl3d-boot -> zonem-boot
  fxgl3d      -> zonem       Java 类名：fxgl3dUser -> zonemUser
  fxgl3d      -> zonem       文档中的品牌写法
  fxgl3d      -> zonem       LICENSE / README 中的品牌写法
  fxgl3d      -> zonem       SQL 种子数据全大写：'fxgl3d ADMIN' -> 'zonem ADMIN'

用法：
  python rename_to_zonem.py            # 预演（dry-run），只打印变更，不落盘
  python rename_to_zonem.py --apply    # 真正执行替换与重命名

安全措施：
  - 默认 dry-run，必须显式 --apply 才修改文件
  - 跳过 .git / .idea / target / node_modules / .xcodemap 等目录及含 NUL 的二进制文件
  - 脚本自身不参与替换（防止替换表被自己改掉）
  - 重命名前做冲突检测（目标已存在、或多个源映射到同一目标时中止，不做任何修改）
  - 执行后对本次替换过的文件做内容残留校验，并全量扫描校验名称残留
  - 仓库根目录本身不会被重命名

注意：若仓库内已有含旧名字的历史报告文件，其内容会被当作正文一并替换；
      执行报告建议输出到仓库外：python rename_to_zonem.py --apply > ..\\rename_report.txt
"""

import argparse
import os
import sys
from pathlib import Path

REPLACEMENTS = [
    ("fxgl3d", "zonem"),
    ("fxgl3d", "zonem"),
    ("fxgl3d", "zonem"),
    ("fxgl3d", "zonem"),
    ("fxgl3d", "zonem"),
    ("fxgl3d", "zonem"),
]

SKIP_DIRS = {".git", ".xcodemap", ".idea", ".vscode", ".claude", "target", "node_modules"}


def replace_str(s):
    for old, new in REPLACEMENTS:
        s = s.replace(old, new)
    return s


def replace_bytes(data):
    counts = {}
    for old, new in REPLACEMENTS:
        ob, nb = old.encode("ascii"), new.encode("ascii")
        n = data.count(ob)
        if n:
            data = data.replace(ob, nb)
            counts[old] = n
    return data, counts


def scan(root, self_path):
    """扫描全仓库，产出内容变更与重命名计划（只读，不落盘）。"""
    content_changes = []  # (path, rel, counts, new_bytes)
    renames = []  # (src, dst)
    binary_skipped = []
    errors = []

    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        current = Path(dirpath)
        if current != root:
            new_name = replace_str(current.name)
            if new_name != current.name:
                renames.append((current, current.with_name(new_name)))
        for fn in sorted(filenames):
            p = current / fn
            if p == self_path:
                continue
            try:
                data = p.read_bytes()
            except OSError as e:
                errors.append("读取失败 {}: {}".format(p, e))
                continue
            if b"\x00" in data:
                binary_skipped.append(p)
            else:
                new_data, counts = replace_bytes(data)
                if counts:
                    content_changes.append((p, p.relative_to(root), counts, new_data))
            new_name = replace_str(fn)
            if new_name != fn:
                renames.append((p, p.with_name(new_name)))
    return content_changes, renames, binary_skipped, errors


def check_rename_conflicts(renames):
    problems = []
    by_target = {}
    for src, dst in renames:
        if dst in by_target:
            problems.append("多个源映射到同一目标: {} 和 {} -> {}".format(
                by_target[dst], src, dst))
        by_target[dst] = src
    for src, dst in renames:
        if dst.exists():
            try:
                same = dst.samefile(src)
            except OSError:
                same = False
            if not same:
                problems.append("目标已存在: {} -> {}".format(src, dst))
    return problems


def verify_content(root, content_changes):
    """校验内容残留：只检查本次替换过的文件（执行后按新路径定位），
    避免把执行期间新产生的文件（如重定向的报告文件）误报为残留。"""
    remain = {old: 0 for old, _ in REPLACEMENTS}
    for _path, rel, _counts, _data in content_changes:
        p = root.joinpath(*[replace_str(seg) for seg in rel.parts])
        if not p.is_file():
            continue
        try:
            data = p.read_bytes()
        except OSError:
            continue
        for old, _ in REPLACEMENTS:
            remain[old] += data.count(old.encode("ascii"))
    return remain


def verify_names(root, self_path):
    """全量扫描文件/目录名残留（跳过目录与脚本自身除外）。"""
    name_hits = []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        current = Path(dirpath)
        if current != root and replace_str(current.name) != current.name:
            name_hits.append(current)
        for fn in filenames:
            p = current / fn
            if p == self_path:
                continue
            if replace_str(fn) != fn:
                name_hits.append(p)
    return name_hits


def main():
    parser = argparse.ArgumentParser(
        description="fxgl3d/bingbaihanji -> zonem/bingbaihanji 批量替换（内容 + 文件/目录名）")
    parser.add_argument("--apply", action="store_true",
                        help="真正执行修改（默认只预演）")
    parser.add_argument("--root", default=str(Path(__file__).resolve().parent),
                        help="仓库根目录（默认脚本所在目录）")
    args = parser.parse_args()

    root = Path(args.root).resolve()
    self_path = Path(__file__).resolve()
    if not root.is_dir():
        print("错误: 根目录不存在: {}".format(root))
        return 1

    print("根目录: {}".format(root))
    print("规则: " + ", ".join("{}->{}".format(o, n) for o, n in REPLACEMENTS))
    if args.apply:
        print("模式: 执行（将修改文件）")
    else:
        print("模式: 预演（dry-run，不落盘；确认无误后加 --apply 执行）")
    print("")

    content_changes, renames, binary_skipped, errors = scan(root, self_path)

    conflicts = check_rename_conflicts(renames)
    if conflicts:
        for c in conflicts:
            print("[冲突] {}".format(c))
        print("存在重命名冲突，已中止，未做任何修改。")
        return 1

    total_hits = 0
    for path, rel, counts, _ in content_changes:
        n = sum(counts.values())
        total_hits += n
        detail = ", ".join("{}:{}".format(k, v) for k, v in counts.items())
        print("[内容] {}: {} 处 ({})".format(path.relative_to(root), n, detail))
    for src, dst in sorted(renames, key=lambda t: len(t[0].parts), reverse=True):
        kind = "目录" if src.is_dir() else "文件"
        print("[重命名:{}] {}  ->  {}".format(
            kind, src.relative_to(root), dst.relative_to(root)))

    n_files = sum(1 for s, _ in renames if s.is_file())
    n_dirs = sum(1 for s, _ in renames if s.is_dir())
    print("")
    print("汇总: 内容变更 {} 个文件 / {} 处; 重命名 {} 个文件 / {} 个目录; "
          "跳过二进制 {} 个".format(
        len(content_changes), total_hits, n_files, n_dirs, len(binary_skipped)))
    for e in errors:
        print("[错误] {}".format(e))

    if not args.apply:
        print("预演结束，未修改任何文件。确认无误后执行: python rename_to_zonem.py --apply")
        return 1 if errors else 0

    written = 0
    for path, rel, counts, new_data in content_changes:
        try:
            path.write_bytes(new_data)
            written += 1
        except OSError as e:
            errors.append("写入失败 {}: {}".format(path, e))
    renamed = 0
    for src, dst in sorted(renames, key=lambda t: len(t[0].parts), reverse=True):
        try:
            src.rename(dst)
            renamed += 1
        except OSError as e:
            errors.append("重命名失败 {} -> {}: {}".format(src, dst, e))
    print("已写入 {} 个文件, 重命名 {} 个路径".format(written, renamed))

    remain = verify_content(root, content_changes)
    name_hits = verify_names(root, self_path)
    leftover_total = sum(remain.values())
    if leftover_total or name_hits:
        print("校验失败，仍有残留:")
        for k, v in remain.items():
            if v:
                print("  内容残留 {}: {} 处".format(k, v))
        for p in name_hits:
            print("  名称残留: {}".format(p.relative_to(root)))
        return 1
    print("校验通过: 未发现 fxgl3d / pig4cloud 残留（脚本自身除外）。")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
