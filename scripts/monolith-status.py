#!/usr/bin/env python3
"""반영 기록을 읽어 원본 변경을 조회한다. fetch·패치 적용·기록 수정은 하지 않는다."""
import argparse
from pathlib import Path
import re
import subprocess


ROOT = Path(__file__).resolve().parents[1]
PACKAGES = {
    "change": ("changerequest", "scope", "estimate", "agreement", "run", "common/ai"),
    "billing": ("billing",),
    "mail": ("mail",),
}
ROWS = {"change": ("(루트) 변경 처리", "change-service", "request-ai"),
        "billing": ("billing-service",), "mail": ("change-service/mail",)}


def git(*args):
    result = subprocess.run(["git", *args], cwd=ROOT, text=True, capture_output=True)
    if result.returncode:
        raise SystemExit(result.stderr.strip())
    return result.stdout.strip()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("service", choices=PACKAGES)
    parser.add_argument("--target", default="monolith/dev",
                        help="조회할 로컬 원격 참조 또는 고정 커밋 (기본: monolith/dev)")
    args = parser.parse_args()
    rows = []
    for line in (ROOT / "docs/monolith-sync.md").read_text().splitlines():
        cells = [cell.strip().strip("`") for cell in line.split("|")[1:-1]]
        if len(cells) >= 5 and cells[0] in ROWS[args.service]:
            rows.append(cells)
    if len(rows) != 1:
        raise SystemExit("반영 기록의 해당 서비스 행을 하나로 확정할 수 없습니다.")
    row = rows[0]
    if "전환 완료" in row[4]:
        raise SystemExit("전환 완료 서비스입니다. 원본 삭제 변경을 적용하지 마세요.")
    base = row[2]
    if not re.fullmatch(r"[0-9a-fA-F]{7,40}", base):
        raise SystemExit(f"기준 커밋 형식을 확인하세요: {base}")
    # 조회 중 fetch가 일어나도 범위가 바뀌지 않도록 해시로 고정한다.
    target = git("rev-parse", "--verify", args.target + "^{commit}")
    source = git("rev-parse", "--verify", base + "^{commit}")
    paths = [f"src/{kind}/java/com/weave/{package}"
             for kind in ("main", "test") for package in PACKAGES[args.service]]
    span = f"{source}..{target}"
    print(f"service: {args.service}\nbase: {source}\ntarget: {target}")
    print("원격 최신화는 별도 실행: git fetch monolith")
    print("\n[담당 코드·테스트 커밋]")
    print(git("log", "--oneline", span, "--", *paths) or "변경 없음")
    print("\n[담당 코드·테스트 파일]")
    print(git("diff", "--stat", span, "--", *paths) or "변경 없음")
    print("\n[MSA 적용 위치: 기존 파일 기준]")
    changed = git("diff", "--name-only", span, "--", *paths).splitlines()
    module = "change-service" if args.service in ("change", "mail") else "billing-service"
    for path in changed:
        candidates = [p for p in (f"{module}/{path}", path) if (ROOT / p).is_file()]
        print(f"{path} -> {', '.join(candidates) if candidates else '신규/삭제 파일: 이관 규칙 확인'}")
    if not changed:
        print("변경 없음")
    print("\n[수동 검토: 설정·마이그레이션·리소스·의존성]")
    print(git("diff", "--stat", span, "--", "src/main/resources",
              "src/test/resources", "build.gradle", "settings.gradle",
              "gradle/libs.versions.toml", "templates") or "변경 없음")
    print("\n[수동 검토: 공개 계약 (담당 서비스 포함)]")
    contracts = [":(glob)src/main/java/com/weave/**/facade/**",
                 ":(glob)src/main/java/com/weave/**/dto/**"]
    print(git("diff", "--name-only", span, "--",
              *contracts) or "변경 없음")
    print("\n조회 결과이며 반영 완료를 의미하지 않습니다. 검증 후 기록을 갱신하세요.")


if __name__ == "__main__":
    main()
