---
name: finish-pr
description: esd-platform PR을 push한 뒤 CI를 기다릴 때, 그리고 병합 조건을 확인해 사용자에게 넘길 때.
---

병합 조건의 정본은 AGENTS.md 5절과 `tools/ci/pr_finish.py`다(결정 213).

1. push 직후: `timeout 3700 python3 tools/ci/pr_finish.py wait <PR> --head-sha "$(git rev-parse HEAD)"`
   - draft를 ready로 바꿀 때는 `gh pr ready` 대신: `timeout 3700 python3 tools/ci/pr_finish.py ready <PR>`
   - 본문을 고칠 때는 `gh pr edit` 대신: `timeout 3700 python3 tools/ci/pr_finish.py edit <PR> --body-file <파일>`
2. 판정만: `python3 tools/ci/pr_finish.py check <PR> [<PR> …]`
3. 병합하지 않는다. 조건을 충족하면 PR 주소와 읽는 순서를 사용자에게 알리고 확인을 기다린다(결정 user-merges-without-account-split). `gh pr merge`를 직접 부르지 않는다.
4. 어느 단계든 끝나면 출력을 사용자에게 바로 보고한다. "사용자 판정이 남은 지적"은 AGENTS 5절의 판정 절차로 넘긴다.
