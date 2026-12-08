#!/usr/bin/env bash
# 바뀐 파일을 보고 CI가 테스트·이미지 빌드할 서비스를 정한다 (.github/workflows/ci-cd.yml의 "변경 범위 확인" 작업이 쓴다)
#
# 사용법:
#   scripts/ci/affected-services.sh --base <SHA> [--head <SHA>]   # 두 커밋 사이의 변경으로 판단 (head 기본값 HEAD)
#   scripts/ci/affected-services.sh --services all|<서비스>[,<서비스>...]  # 대상을 직접 지정 (수동 실행)
#   git diff --name-only ... | scripts/ci/affected-services.sh --files-from -  # 파일 목록으로 판단 (규칙 확인용)
#
# 로컬 예: 지금 브랜치가 dev 대비 무엇을 빌드하게 되는지 보기
#   scripts/ci/affected-services.sh --base origin/dev
#
# 출력 (GITHUB_OUTPUT이 있으면 거기에도 쓴다):
#   services     이미지를 빌드할 서비스 JSON 배열   예: ["identity-service"]
#   run_tests    빌드·테스트를 돌릴지 (true/false)
#   modules      빌드·테스트할 Gradle 모듈 JSON 배열 예: ["identity-service","architecture-test"]
#                CI는 모듈마다 job을 따로 띄워 ./gradlew :<모듈>:build 를 동시에 돌린다
#                (전체면 build.gradle이 있는 모든 최상위 폴더: shared-lib, 서비스들, architecture-test)
#   reason       이렇게 정한 이유 (요약 표시용)
#
# 판단 규칙 (위에서부터 먼저 맞는 규칙을 쓴다. 규칙에 없는 경로는 안전하게 전체로 본다):
#   <서비스>/src/test/**                       → 그 서비스 테스트만 (이미지에 들어가지 않으므로 이미지는 안 만든다)
#   <서비스>/**                                → 그 서비스 테스트 + 이미지
#   CI 자체(ci-cd.yml, scripts/ci/**)          → 전체
#   shared-lib/**, 루트 Gradle 설정(build.gradle, settings.gradle, gradle.properties, gradle/**, gradlew*), .dockerignore
#                                              → 전체 (모든 서비스가 shared-lib와 루트 빌드 설정을 쓴다)
#   architecture-test/**                       → 구조 테스트만
#   문서(docs/**, src 밖의 *.md), 로컬 전용(compose.yaml, docker/**, scripts/**), 그 밖의 .github/**, .gitignore, .gitleaksignore
#                                              → 없음 (시크릿 스캔은 항상 따로 돈다)
#   서비스는 <이름>-service/Dockerfile이 있는 폴더다. 새 서비스를 추가해도 이 파일은 고치지 않는다.
#   서비스끼리는 서로 의존할 수 없으므로(루트 build.gradle이 막는다) 경로만 보고 영향 범위를 정할 수 있다.
#   서비스 중 하나라도 테스트하면 architecture-test(모듈 경계·내부 API 경로 검사)도 같이 돌린다.
#   전체일 때만 shared-lib 테스트를 돌린다 (shared-lib가 바뀌면 전체가 되므로 서비스 변경만으로는 돌릴 필요가 없다).

set -euo pipefail

usage() {
    sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//' >&2
    exit 2
}

BASE=""
HEAD_REF="HEAD"
SERVICES_INPUT=""
FILES_FROM=""

while [ $# -gt 0 ]; do
    case "$1" in
        --base) BASE="${2-}"; shift 2 ;;
        --head) HEAD_REF="${2-}"; shift 2 ;;
        --services) SERVICES_INPUT="${2-}"; shift 2 ;;
        --files-from) FILES_FROM="${2-}"; shift 2 ;;
        -h|--help) usage ;;
        *) echo "알 수 없는 인자: $1" >&2; usage ;;
    esac
done

# 레포 루트에서 실행한다 (서비스 폴더 탐색이 루트 기준)
cd "$(git rev-parse --show-toplevel)"

# ── 서비스 목록: <이름>-service/Dockerfile이 있는 폴더 ─────────────────────────
ALL_SERVICES=""
for dockerfile in *-service/Dockerfile; do
    [ -f "$dockerfile" ] || continue
    ALL_SERVICES="${ALL_SERVICES}${dockerfile%%/*}"$'\n'
done
ALL_SERVICES="$(printf '%s' "$ALL_SERVICES" | sed '/^$/d' | sort -u)"

if [ -z "$ALL_SERVICES" ]; then
    echo "서비스(<이름>-service/Dockerfile)를 찾지 못했습니다." >&2
    exit 1
fi

is_service() {
    printf '%s\n' "$ALL_SERVICES" | grep -qxF -- "$1"
}

# ── Gradle 모듈 목록: build.gradle이 있는 최상위 폴더 (settings.gradle도 폴더가 있는 모듈만 등록한다) ──
ALL_MODULES=""
for buildfile in */build.gradle; do
    [ -f "$buildfile" ] || continue
    ALL_MODULES="${ALL_MODULES}${buildfile%%/*}"$'\n'
done
ALL_MODULES="$(printf '%s' "$ALL_MODULES" | sed '/^$/d' | sort -u)"

# ── 결과 상태 ─────────────────────────────────────────────────────────────────
MODE=""              # all | selected
IMAGE_SERVICES=""    # 이미지를 만들 서비스 (줄바꿈 구분)
TEST_SERVICES=""     # 테스트할 서비스 (줄바꿈 구분)
RUN_ARCH_TEST=false
REASON=""

add_line() { # $1=기존 목록 $2=추가할 값
    printf '%s\n%s' "$1" "$2"
}

select_all() {
    MODE=all
    REASON="$1"
}

# ── 1) 대상을 직접 지정한 경우 (수동 실행) ────────────────────────────────────
if [ -n "$SERVICES_INPUT" ]; then
    if [ "$SERVICES_INPUT" = "all" ]; then
        select_all "수동 실행: 전체"
    else
        MODE=selected
        old_ifs="$IFS"; IFS=','
        for name in $SERVICES_INPUT; do
            name="$(printf '%s' "$name" | tr -d '[:space:]')"
            [ -n "$name" ] || continue
            if ! is_service "$name"; then
                IFS="$old_ifs"
                echo "없는 서비스입니다: '$name' (가능한 값: all, $(printf '%s' "$ALL_SERVICES" | paste -sd, -))" >&2
                exit 1
            fi
            IMAGE_SERVICES="$(add_line "$IMAGE_SERVICES" "$name")"
            TEST_SERVICES="$(add_line "$TEST_SERVICES" "$name")"
        done
        IFS="$old_ifs"
        if [ -z "$(printf '%s' "$IMAGE_SERVICES" | sed '/^$/d')" ]; then
            echo "--services에 서비스가 없습니다." >&2
            exit 1
        fi
        RUN_ARCH_TEST=true
        REASON="수동 실행: ${SERVICES_INPUT}"
    fi
fi

# ── 2) 바뀐 파일 목록 구하기 ──────────────────────────────────────────────────
CHANGED=""
if [ -z "$MODE" ]; then
    if [ -n "$FILES_FROM" ]; then
        if [ "$FILES_FROM" = "-" ]; then
            CHANGED="$(cat)"
        else
            CHANGED="$(cat "$FILES_FROM")"
        fi
    elif [ -z "$BASE" ] || printf '%s' "$BASE" | grep -qE '^0+$'; then
        # 새 브랜치 첫 푸시 등 비교할 이전 커밋이 없을 때
        select_all "비교 기준 커밋이 없음"
    elif ! git cat-file -e "${BASE}^{commit}" 2>/dev/null || ! git cat-file -e "${HEAD_REF}^{commit}" 2>/dev/null; then
        # 강제 푸시로 이전 커밋이 사라졌거나 체크아웃 기록이 얕을 때
        select_all "비교 기준 커밋(${BASE})을 찾을 수 없음"
    elif ! CHANGED="$(git diff --name-only "${BASE}...${HEAD_REF}")"; then
        select_all "변경 파일 목록을 구하지 못함"
    fi
fi

# ── 3) 파일마다 규칙 적용 ─────────────────────────────────────────────────────
if [ -z "$MODE" ]; then
    MODE=selected
    while IFS= read -r file; do
        [ -n "$file" ] || continue
        case "$file" in
            # CI 자체가 바뀌면 전부 다시 확인한다
            .github/workflows/ci-cd.yml|scripts/ci/*)
                select_all "CI 설정 변경: ${file}"; break ;;
            # 모든 서비스가 쓰는 공통 코드·빌드 설정
            shared-lib/*|build.gradle|settings.gradle|gradle.properties|gradle/*|gradlew|gradlew.bat|.dockerignore)
                select_all "공통 변경: ${file}"; break ;;
            # 문서 (src 안의 .md는 리소스일 수 있으므로 문서로 보지 않는다)
            */src/*.md) ;; # 아무것도 하지 않고 아래 서비스 규칙으로 넘긴다 (다음 줄의 *.md에 걸리지 않게)
            docs/*|*.md) continue ;;
            # 로컬 전용·저장소 설정 파일
            compose.yaml|docker/*|scripts/*|.github/*|.gitignore|.gitleaksignore) continue ;;
            architecture-test/*)
                RUN_ARCH_TEST=true; continue ;;
        esac

        case "$file" in
            *-service/*)
                svc="${file%%/*}"
                if ! is_service "$svc"; then
                    # Dockerfile이 아직 없는 새 서비스 폴더: 어떻게 빌드할지 모르므로 전체로 본다
                    select_all "Dockerfile 없는 서비스 폴더 변경: ${file}"; break
                fi
                TEST_SERVICES="$(add_line "$TEST_SERVICES" "$svc")"
                RUN_ARCH_TEST=true
                case "$file" in
                    "$svc"/src/test/*) ;; # 테스트 코드는 이미지에 들어가지 않는다
                    *) IMAGE_SERVICES="$(add_line "$IMAGE_SERVICES" "$svc")" ;;
                esac
                ;;
            *)
                select_all "규칙에 없는 경로: ${file}"; break ;;
        esac
    done <<EOF
$CHANGED
EOF
    if [ "$MODE" = selected ] && [ -z "$REASON" ]; then
        if [ -z "$(printf '%s' "$TEST_SERVICES" | sed '/^$/d')" ] && [ "$RUN_ARCH_TEST" = false ]; then
            REASON="빌드할 변경 없음 (문서·로컬 전용 파일만 변경)"
        else
            REASON="변경된 서비스만"
        fi
    fi
fi

# ── 4) 결과 만들기 ────────────────────────────────────────────────────────────
if [ "$MODE" = all ]; then
    IMAGE_SERVICES="$ALL_SERVICES"
    TEST_MODULES="$ALL_MODULES"
else
    IMAGE_SERVICES="$(printf '%s\n' "$IMAGE_SERVICES" | sed '/^$/d' | sort -u)"
    TEST_MODULES="$(printf '%s\n' "$TEST_SERVICES" | sed '/^$/d' | sort -u)"
    if [ "$RUN_ARCH_TEST" = true ]; then
        TEST_MODULES="$(add_line "$TEST_MODULES" architecture-test | sed '/^$/d')"
    fi
fi
if [ -n "$TEST_MODULES" ]; then RUN_TESTS=true; else RUN_TESTS=false; fi

to_json() { # 줄바꿈으로 나눈 목록 → JSON 문자열 배열
    local json="[" first=true item
    if [ -n "$1" ]; then
        while IFS= read -r item; do
            if [ "$first" = true ]; then first=false; else json="${json},"; fi
            json="${json}\"${item}\""
        done <<EOF
$1
EOF
    fi
    printf '%s]' "$json"
}

SERVICES_JSON="$(to_json "$IMAGE_SERVICES")"
MODULES_JSON="$(to_json "$TEST_MODULES")"

echo "services=${SERVICES_JSON}"
echo "run_tests=${RUN_TESTS}"
echo "modules=${MODULES_JSON}"
echo "reason=${REASON}"

if [ -n "${GITHUB_OUTPUT:-}" ]; then
    {
        echo "services=${SERVICES_JSON}"
        echo "run_tests=${RUN_TESTS}"
        echo "modules=${MODULES_JSON}"
        echo "reason=${REASON}"
    } >> "$GITHUB_OUTPUT"
fi
