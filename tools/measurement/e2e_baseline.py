#!/usr/bin/env python3
"""Kafka 기준선 층 1(E2E) 회차들을 돈다(E13·결정 230·231). 한 회차 = ``verify-jib.py --measure`` 한 번 = 새 격리 스택 하나.

    # 주문률 단계 탐색(결정 230: 2 → 5 → 10 → 20 → 40/s, 단계마다 1회)
    python3 -B tools/measurement/e2e_baseline.py stages --series explore-1 --rates 2,5,10,20,40 --seconds 180 --warmup 30
    # 장애 회차(시나리오 3~6)
    python3 -B tools/measurement/e2e_baseline.py stages --series s3-r1 --rates 2 --seconds 300 --warmup 30 \\
        --fault db-revoke:at=120,for=3,table=stove_license.product_license
    # 계측 확인(결정 230 Smoke): 저부하 정상 회차 1번 + 장애 4종을 한 번씩 넣은 회차 1번
    python3 -B tools/measurement/e2e_baseline.py smoke

회차마다 이전 회차의 메시지·offset·재시도 상태·업무 데이터가 섞이지 않게 스택을 새로 띄운다(결정 230). 회차 전후를
``measure_guard.py``로 감싼다. 진행 상태는 ``runs/E13/<series>/state.json``에 남겨, 끊기면 끝난 회차를 건너뛰고 그 회차만 다시
돈다. 회차 결과(verify-jib 의 ``result.json``·``load.json``·``timeseries.json`` 등)는 verify-jib 가 만든 폴더에 있고, 여기서는
그 경로와 요약만 모으며 ``e2e_graphs.py``로 그래프를 그린다. 판정(결정 231)은 하지 않는다.
"""
import argparse
import json
import re
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GUARD_ALLOW = "messaging-measure-"
# 종료 코드: 0 모두 끝남, 1 실패한 회차가 있음, 2 다른 컨테이너 보존 위반으로 멈춤, 3 장애 복원을 확인하지 못해 멈춤.
# 2·3 은 다음 회차·smoke 를 돌리지 않는다.
GUARD_VIOLATION = 2
RESTORE_UNCONFIRMED = 3
CONDITION_KEYS = ("seconds", "warmup", "buyers", "faults")
_SERIES = re.compile(r"^[a-z0-9][a-z0-9.-]{0,40}$")
# 장애 4종을 한 회차에 겹치지 않게 넣는다(첫 주문 기준 초). 권한 회수와 재시작은 둘 다 License 에 넣지만 37초 떨어져 있어
# 시각으로 구분되고, 나머지는 흔적이 남는 토픽·소비 그룹이 다르다.
SMOKE_FAULTS = [
    "db-revoke:at=40,for=3,table=stove_license.product_license",   # 재시도 창보다 짧다 → 재시도 뒤 완료
    "malformed:at=60,topic=stove.order.v1,count=1",                 # 그 토픽 소비 그룹마다 격리
    # 소비자 재시작(E13 시나리오 5). settlement 는 소비를 꺼 두어(결정 settlement-consumption-off) 죽여도 흔적이 없다.
    "kill:at=80,for=10,service=license",
    "dlt-limit:at=100,for=15,limit=512",                            # 결정 235 Store DLT 쓰기 거부 → 복구 뒤 단일 저장
]


def rates(text):
    values = [float(value) for value in text.split(",") if value.strip()]
    if not values or any(value <= 0 for value in values):
        raise argparse.ArgumentTypeError("주문률은 0보다 큰 수의 쉼표 목록이다: " + text)
    return values


def stage_name(rate):
    return ("r%g" % rate).replace(".", "_")


def verify_command(options, rate, skip_build):
    command = [sys.executable, "-B", str(ROOT / "tools/verification/verify-jib.py"), "--measure",
               "--load-rate", "%g" % rate, "--load-duration", str(options.seconds), "--load-warmup", str(options.warmup),
               "--load-buyers", str(options.buyers)]
    for spec in options.fault or []:
        command += ["--fault", spec]
    if skip_build:
        command.append("--skip-build")
    return command


def evidence_path(log_text):
    matched = re.search(r"^Evidence: (.+)$", log_text, re.M)
    return matched.group(1).strip() if matched else None


def stage_summary(result):
    """verify-jib ``result.json`` → 단계 한 줄 요약(판정 없이 값만)."""
    measurement = result.get("measurement") or {}
    series = measurement.get("timeseries") or {}
    journey = measurement.get("journey") or {}
    return {"complete": result.get("complete", False), "error": result.get("error"),
            "valid": (measurement.get("validity") or {}).get("valid"),
            "reasons": (measurement.get("validity") or {}).get("reasons"),
            "outcome": (measurement.get("validity") or {}).get("outcome"),
            "achieved_rate": (measurement.get("generator") or {}).get("achievedRate"),
            "rates": series.get("rates"), "outstanding_drain_seconds": series.get("outstanding_drain_seconds"),
            "backlog_drain_seconds": series.get("backlog_drain_seconds"),
            "unresolved": series.get("unresolved"),
            "paid_to_basis": journey.get("paid_to_basis"),
            "faults": [{"kind": fault["kind"], "problems": fault["problems"]}
                       for fault in ((measurement.get("faults") or {}).get("faults") or [])],
            "restore_unconfirmed": (measurement.get("faults") or {}).get("restore_unconfirmed") or []}


def stop_code(summary, guard_returncode):
    """이 회차 뒤 계열을 멈출 종료 코드(계속하면 None). 다른 컨테이너 보존 위반, 그다음 복원을 확인하지 못한 장애."""
    if guard_returncode != 0:
        return GUARD_VIOLATION
    if summary.get("restore_unconfirmed"):
        return RESTORE_UNCONFIRMED
    return None


def load_state(path):
    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else {"stages": {}}


def run_stages(options):
    if not _SERIES.match(options.series):
        raise SystemExit("계열 이름은 소문자·숫자·점·하이픈 40자 이하다: " + options.series)
    series_dir = Path(options.run_root) / options.series
    series_dir.mkdir(parents=True, exist_ok=True)
    state_file = series_dir / "state.json"
    state = load_state(state_file)
    conditions = {"seconds": options.seconds, "warmup": options.warmup, "buyers": options.buyers,
                  "faults": list(options.fault or [])}
    mismatch = condition_mismatch(state, conditions)
    if mismatch:
        # 조건이 다른 회차를 한 계열로 섞지 않는다(PR #254 리뷰 R3). 새 계열 이름으로 돌린다.
        raise SystemExit("계열 %s 는 다른 조건으로 시작했다(%s) — 새 --series 를 쓴다" % (options.series, mismatch))
    state.update(conditions)
    state["rates"] = sorted(set(state.get("rates", [])) | set(options.rates))
    built = options.skip_build
    failures = 0
    for rate in options.rates:
        name = stage_name(rate)
        previous = state["stages"].get(name)
        if previous and previous.get("summary", {}).get("complete"):
            print("건너뜀(끝난 회차): %s %s" % (name, previous.get("evidence")), flush=True)
            continue
        guard = "%s-%s" % (options.series, name)
        subprocess.run([sys.executable, str(ROOT / "tools/ci/measure_guard.py"), "before", "--name", guard,
                        "--allow", GUARD_ALLOW], cwd=ROOT, check=True)
        log_file = series_dir / (name + ".log")
        started = time.time()
        with log_file.open("w", encoding="utf-8") as log:
            completed = subprocess.run(verify_command(options, rate, built), cwd=ROOT, stdout=log, stderr=subprocess.STDOUT)

        guard_result = subprocess.run([sys.executable, str(ROOT / "tools/ci/measure_guard.py"), "after", "--name", guard],
                                      cwd=ROOT, capture_output=True, text=True)
        evidence = evidence_path(log_file.read_text(encoding="utf-8"))
        result_file = Path(evidence) / "result.json" if evidence else None
        summary = stage_summary(json.loads(result_file.read_text())) if result_file and result_file.exists() else {
            "complete": False, "error": "result.json 이 없다(verify-jib 종료 %d)" % completed.returncode}
        summary["exit_code"] = completed.returncode
        # 앱이 떠서 이미지 검사까지 갔으면 이미지가 있다. 그때부터만 다음 회차가 빌드를 건너뛴다(PR #254 리뷰 R5).
        if result_file and result_file.exists() and json.loads(result_file.read_text()).get("applications"):
            built = True
        summary["guard"] = {"exit_code": guard_result.returncode, "output": guard_result.stdout.strip()[-500:]}
        stop = stop_code(summary, guard_result.returncode)
        if stop is not None:
            summary["complete"] = False
        state["stages"][name] = {"rate": rate, "evidence": evidence, "seconds_taken": round(time.time() - started),
                                 "summary": summary}
        state_file.write_text(json.dumps(state, ensure_ascii=False, indent=2), encoding="utf-8")
        if evidence and (Path(evidence) / "timeseries.json").exists():
            subprocess.run([sys.executable, "-B", str(ROOT / "tools/measurement/e2e_graphs.py"),
                            str(Path(evidence) / "timeseries.json")], cwd=ROOT, check=False)
        ok = completed.returncode == 0 and summary["complete"]
        print("%s: %s %s" % (name, "끝남" if ok else "실패", evidence), flush=True)
        if not ok:
            failures += 1
            if stop == GUARD_VIOLATION:
                # 다른 컨테이너가 남거나 사라졌다. 다음 회차를 돌리지 않는다(AGENTS 5절 격리·보존).
                print(guard_result.stdout, flush=True)
                return GUARD_VIOLATION
            if stop == RESTORE_UNCONFIRMED:
                # 장애를 되돌렸는지 확인하지 못했다. 다음 회차를 돌리지 않는다(PR #254 재리뷰 2).
                print("복원 미확인 장애: %s" % summary["restore_unconfirmed"], flush=True)
                return RESTORE_UNCONFIRMED
    return 1 if failures else 0


def condition_mismatch(state, conditions):
    """저장된 계열 조건과 지금 조건이 다른 키(처음이면 빈 목록)."""
    if not state.get("stages"):
        return []
    return [key for key in CONDITION_KEYS if key in state and state[key] != conditions[key]]


def smoke_problems(state):
    """smoke 판정: 정상 회차는 유효·해소, 장애 회차는 네 장애가 모두 계획대로 일어나고 되돌려졌는가."""
    problems = []
    normal = state.get("normal", {}).get("summary", {})
    if not normal.get("complete") or not normal.get("valid"):
        problems.append("정상 회차 무효: %s %s" % (normal.get("error"), normal.get("reasons")))
    if normal.get("unresolved"):
        problems.append("정상 회차 미해소 %s건" % normal["unresolved"])
    faulted = state.get("faults", {}).get("summary", {})
    kinds = [fault["kind"] for fault in faulted.get("faults") or []]
    if sorted(kinds) != sorted(spec.split(":", 1)[0] for spec in SMOKE_FAULTS):
        problems.append("장애 회차에 계획한 장애가 다 없다: %s" % kinds)
    for fault in faulted.get("faults") or []:
        problems += ["%s: %s" % (fault["kind"], problem) for problem in fault["problems"]]
    if not faulted.get("complete") or not faulted.get("valid"):
        problems.append("장애 회차 무효: %s %s" % (faulted.get("error"), faulted.get("reasons")))
    return problems


def images_built(results):
    """정상 회차가 앱을 띄워 이미지 검사까지 갔는가(그 회차의 result.json 에 앱 목록이 있다)."""
    evidence = (results.get("normal") or {}).get("evidence")
    result_file = Path(evidence) / "result.json" if evidence else None
    return bool(result_file and result_file.exists() and json.loads(result_file.read_text()).get("applications"))


def smoke(options):
    stamp = time.strftime("%Y%m%d%H%M%S")
    results = {}
    for label, faults in (("normal", []), ("faults", SMOKE_FAULTS)):
        # 장애 회차는 정상 회차가 이미지를 실제로 만들었을 때만 빌드를 건너뛴다(재리뷰 R5).
        stage_options = argparse.Namespace(series="smoke-%s-%s" % (label, stamp), rates=[2.0], seconds=120, warmup=10,
                                           buyers=20, fault=faults, run_root=options.run_root,
                                           skip_build=options.skip_build or (label == "faults" and images_built(results)))
        code = run_stages(stage_options)
        stage = load_state(Path(options.run_root) / stage_options.series / "state.json")["stages"].get(stage_name(2.0), {})
        results[label] = stage
        if code == GUARD_VIOLATION:
            print("smoke: 중단 — %s 회차에서 다른 컨테이너 보존 위반(measure_guard)" % label)
            return GUARD_VIOLATION
        if code == RESTORE_UNCONFIRMED:
            print("smoke: 중단 — %s 회차에서 장애 복원을 확인하지 못했다" % label)
            return RESTORE_UNCONFIRMED
    problems = smoke_problems(results)
    for label, stage in results.items():
        print("%s: %s" % (label, stage.get("evidence")))
    print("smoke: %s" % ("통과" if not problems else "실패"))
    for problem in problems:
        print("  - " + problem)
    return 1 if problems else 0


def parser():
    root = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    commands = root.add_subparsers(dest="command", required=True)
    stages = commands.add_parser("stages")
    stages.add_argument("--series", required=True)
    stages.add_argument("--rates", type=rates, required=True, help="쉼표로 나눈 주문률(초당 주문)")
    stages.add_argument("--seconds", type=int, required=True)
    stages.add_argument("--warmup", type=int, default=30)
    stages.add_argument("--buyers", type=int, default=20)
    stages.add_argument("--fault", action="append", default=[], help="verify-jib.py --fault 와 같은 형식(여러 번)")
    for command in (stages, commands.add_parser("smoke")):
        command.add_argument("--run-root", default=str(ROOT / "runs" / "E13"))
        command.add_argument("--skip-build", action="store_true", help="이미 만든 이미지를 쓴다")
    return root


def main(argv=None):
    options = parser().parse_args(argv)
    return smoke(options) if options.command == "smoke" else run_stages(options)


if __name__ == "__main__":
    sys.exit(main())
