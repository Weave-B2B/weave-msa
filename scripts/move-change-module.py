#!/usr/bin/env python3
"""변경 처리 코드를 이동한다. 기본은 계획 조회, --apply일 때만 이동한다."""
import argparse
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PACKAGES = ("changerequest", "scope", "estimate", "agreement", "run", "common/ai", "change")
# 루트 앱·외부 Facade·조립 계층을 사용하는 통합 테스트는 루트에 유지한다.
ROOT_TEST_MARKERS = ("@SpringBootTest", "@DataJpaTest", "@WebMvcTest", "com.weave.integration.",
                     "com.weave.project.", "com.weave.common.facade.", "com.weave.common.dto.",
                     "com.weave.common.entity.", "com.weave.common.security.", "com.weave.WeaveApplication")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    plan = []
    for package in PACKAGES:
        for kind in ("main", "test"):
            folder = ROOT / "src" / kind / "java/com/weave" / package
            if not folder.exists():
                continue
            for source in sorted(folder.rglob("*.java")):
                if kind == "test" and any(marker in source.read_text() for marker in ROOT_TEST_MARKERS):
                    continue
                plan.append((source, ROOT / "change-service" / source.relative_to(ROOT)))
    resources = ROOT / "src/test/resources"
    if resources.exists():
        for source in sorted(resources.rglob("*")):
            if source.is_file():
                plan.append((source, ROOT / "change-service" / source.relative_to(ROOT)))
    # 충돌을 전부 확인한 다음 이동한다. 기존 파일을 덮어쓰지 않는다.
    for _, target in plan:
        if target.exists():
            raise SystemExit(f"대상 파일이 이미 있습니다: {target}")
    print(f"{len(plan)} files; mode={'apply' if args.apply else 'dry-run'}")
    for source, target in plan:
        print(f"{source.relative_to(ROOT)} -> {target.relative_to(ROOT)}")
    if args.apply:
        for source, target in plan:
            target.parent.mkdir(parents=True, exist_ok=True)
            source.rename(target)


if __name__ == "__main__":
    main()
