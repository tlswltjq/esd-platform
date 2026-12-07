#!/usr/bin/env python3
"""PreToolUse hook: 이슈와 PR의 기존 글을 고치거나 지우는 gh 명령을 막는다.

규칙은 AGENTS.md에 있다. 병합 전 PR 본문 갱신(gh pr edit)은 막지 않는다.
"""
import json
import re
import sys

# gh가 명령 자리에 있을 때만 본다(문자열 안의 언급은 넘긴다).
GH = r"(?:^|[;&|(]\s*)(?:\w+=\S*\s+)*gh\b"
ARG = r"[^;&|]*"

BLOCKED = [
    (GH + ARG + r"\bissue\s+(edit|delete)\b", "gh issue edit/delete"),
    (GH + ARG + r"\b(issue|pr)\s+comment\b" + ARG + r"--(edit|delete)-last\b", "gh issue/pr comment --edit-last/--delete-last"),
    (
        GH + ARG + r"\bapi\b"
        + r"(?=" + ARG + r"(-X\s*|--method[ =])['\"]?(PATCH|DELETE|PUT)\b)"
        + r"(?=" + ARG + r"\b(issues|pulls)/comments/\d+|" + ARG
        + r"\bissues/\d+(?!\d|/comments\b|/labels\b|/assignees\b|/lock\b|/reactions\b))",
        "gh api PATCH/DELETE on an issue or a comment",
    ),
    (
        GH + ARG + r"\bapi\b" + ARG + r"\bgraphql\b" + ARG
        + r"\b(update|delete)(Issue|IssueComment|PullRequestReviewComment|PullRequestReview)\b",
        "gh api graphql update/delete mutation",
    ),
]


def main() -> int:
    try:
        payload = json.load(sys.stdin)
    except ValueError:
        return 0
    command = (payload.get("tool_input") or {}).get("command") or ""
    flat = " ".join(command.replace("\n", " ; ").split())
    for pattern, label in BLOCKED:
        if re.search(pattern, flat, re.IGNORECASE):
            print(
                f"막힘: {label}. 이슈와 PR의 본문과 기존 댓글은 고치거나 지우지 않고 "
                "새 댓글로 덧붙인다(AGENTS.md).",
                file=sys.stderr,
            )
            return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
