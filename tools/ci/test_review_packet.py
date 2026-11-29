from pathlib import Path
import subprocess
import tempfile
import unittest

import review_packet

DECISIONS = ('# 결정\n\n<a id="one"></a>\n## 1. 첫째\n- 문제: 하나\n\n<a id="ten"></a>\n## 10. 열째\n- 문제: 열\n\n'
             '## 100. 백째\n- 문제: 백\n\n<a id="spec-root"></a>\n## 스펙 위치\n- 문제: 루트\n\n---\n\n## 검증하며 드러난 것\n끝\n')
AGENTS = '# 작업 기준\n\n## 2. 문서 규칙\n문서\n\n## 3. 코드 규칙\n\n- 명시적 타입\n\n## 4. 모듈 책임\n모듈\n'
REQUIREMENTS = ('# 요구사항\n\n### R1. 접수\n#### 수용 기준\n1. `Receiver`가 받는다\n\n'
                '### R2. 조회\n1. 읽기\n\n### R12. 보류\n1. `Holder`가 멈춘다\n\n## 범위 밖\n없음\n')


class SectionTest(unittest.TestCase):
    def test_stops_at_same_or_higher_heading(self):
        self.assertEqual('## 3. 코드 규칙\n\n- 명시적 타입\n', review_packet.section(AGENTS, '## 3. '))
        self.assertIn('#### 수용 기준', review_packet.section(REQUIREMENTS, '### R1. '))
        self.assertEqual('## 1. 첫째\n- 문제: 하나\n', review_packet.section(DECISIONS, '## 1. '))
        self.assertNotIn('R2', review_packet.section(REQUIREMENTS, '### R1. '))
        self.assertEqual('', review_packet.section(AGENTS, '## 9. '))

    def test_decision_prefix_does_not_match_longer_numbers(self):
        self.assertEqual(['<a id="ten"></a>\n## 10. 열째\n- 문제: 열\n'], review_packet.decision_sections(DECISIONS, [10]))
        self.assertEqual(['## 100. 백째\n- 문제: 백\n'], review_packet.decision_sections(DECISIONS, [100]))
        self.assertEqual([], review_packet.decision_sections(DECISIONS, [7]))

    def test_named_decision_section(self):
        # 결정 decision-name-ids: 새 결정은 식별자로 찾는다.
        self.assertEqual(['<a id="spec-root"></a>\n## 스펙 위치\n- 문제: 루트\n'],
                         review_packet.decision_sections(DECISIONS, ['spec-root']))
        self.assertEqual(['- 스펙 위치'], review_packet.decision_titles(DECISIONS, ['spec-root']))
        self.assertEqual([], review_packet.decision_sections(DECISIONS, ['one']))

    def test_r1_named_section_comes_from_its_anchor_not_a_matching_title(self):
        # PR #259 R1: 같은 제목이나 접두어 제목이 앞에 있어도 그 식별자 앵커의 절을 넣는다.
        text = ('<a id="a-one"></a>\n## 스펙 위치 바꿈\n- 문제: 앞\n\n<a id="a-two"></a>\n## 스펙 위치\n- 문제: 뒤\n\n'
                "<a id='a-three'></a>\n## 스펙 위치\n- 문제: 셋\n")
        self.assertEqual(['<a id="a-two"></a>\n## 스펙 위치\n- 문제: 뒤\n'], review_packet.decision_sections(text, ['a-two']))
        self.assertEqual(["<a id='a-three'></a>\n## 스펙 위치\n- 문제: 셋\n"], review_packet.decision_sections(text, ['a-three']))


class ReferenceTest(unittest.TestCase):
    def test_decision_numbers_split_joined_lists(self):
        self.assertEqual([110, 111, 122, 128, 140],
                         review_packet.decision_numbers('결정 110·111 과 결정 128·122', '[결정 140](x)'))
        self.assertEqual([], review_packet.decision_numbers('', None))

    def test_decision_keys_keep_only_named_decisions_that_exist(self):
        # 숫자 앵커(one)·없는 식별자는 이름 결정이 아니다.
        self.assertEqual([10, 'spec-root'], review_packet.decision_keys(
            DECISIONS, '결정 `spec-root`와 [결정 one](x), 결정 no-such-id', '결정 10'))

    def test_requirement_numbers_take_the_top_level(self):
        self.assertEqual({8, 12, 13}, review_packet.requirement_numbers('R12.10, R8-3', 'R13 절'))
        self.assertEqual(set(), review_packet.requirement_numbers('ORDER_R1 PR #12 R2D2'))
        # 리뷰 2: 한국어 조사가 붙어도 잡는다.
        self.assertEqual({1, 6}, review_packet.requirement_numbers('R1의 공개 상태, R6-5를 지킨다'))

    def test_modules_and_changed_classes(self):
        files = ['apps/payment/src/main/java/a/Holder.java', 'apps/payment/src/test/java/a/HolderTest.java',
                 'specs/license/design.md', 'docs/decisions.md', 'tools/ci/x.py']
        self.assertEqual(['license', 'payment'], review_packet.modules(files))
        self.assertEqual(['Holder'], review_packet.changed_classes(files))

    def test_requirement_sections_full_by_number_and_titles_by_class(self):
        full, titles = review_packet.requirement_sections(REQUIREMENTS, {2}, ['Holder'])
        self.assertEqual(['### R2. 조회'], [p.split('\n')[0] for p in full])
        self.assertEqual(['### R12. 보류'], titles)

    def test_numbers_come_from_changed_lines_and_uncommented_body(self):
        diff = 'diff --git a/x b/x\n--- a/x\n+++ b/x\n@@\n 문맥 결정 7\n+추가 결정 8\n-삭제 결정 9\n'
        self.assertEqual([8, 9], review_packet.decision_numbers(review_packet.changed_lines(diff)))
        self.assertEqual([], review_packet.decision_numbers(review_packet.without_comments('<!-- 결정 137 -->')))

    def test_own_decisions_are_the_body_section_and_commit_subjects(self):
        body = '## 맡은 항목\n- 결정 번호: 5\n\n## 이번 PR의 결정\n\n- [결정 6](x) — 선택\n\n## 계획과 구현\n결정 7 참고\n'
        self.assertEqual([6, 9], review_packet.own_decisions(body, 'fix: 무엇 (결정 9)\n'))
        body = '## 이번 PR의 결정\n\n- [결정 spec-root](x) — 선택\n'
        self.assertEqual(['spec-root'], review_packet.own_decisions(body, '', DECISIONS))

    def test_diff_order_puts_production_code_first_and_docs_last(self):
        files = ['docs/a.md', 'apps/x/src/test/java/T.java', 'tools/ci/test_y.py', 'apps/x/src/main/java/M.java',
                 'apps/x/src/main/resources/db/migration/V2__a.sql', 'infra/a.yml']
        self.assertEqual(['apps/x/src/main/java/M.java', 'apps/x/src/main/resources/db/migration/V2__a.sql',
                          'apps/x/src/test/java/T.java', 'tools/ci/test_y.py', 'infra/a.yml', 'docs/a.md'],
                         sorted(files, key=lambda f: (review_packet.group(f), f)))


class BuildTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.git('init', '-q')
        self.git('symbolic-ref', 'HEAD', 'refs/heads/main')
        self.git('config', 'user.email', 't@example.com')
        self.git('config', 'user.name', 't')
        self.write('AGENTS.md', AGENTS)
        self.write('docs/decisions.md', DECISIONS)
        self.write('specs/payment/requirements.md', REQUIREMENTS)
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder {}\n')
        self.commit('base')
        self.base = self.git('rev-parse', 'HEAD').strip()

    def tearDown(self):
        self.tmp.cleanup()

    def git(self, *args):
        return subprocess.run(['git', '-C', str(self.root), *args], check=True, capture_output=True, text=True).stdout

    def write(self, path, text):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding='utf-8')

    def commit(self, message):
        self.git('add', '-A')
        self.git('commit', '-q', '-m', message)

    def test_packet_order_and_contents(self):
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int x; }\n')
        self.write('docs/note.md', '메모\n')
        self.commit('fix: 보류 (결정 10)')
        packet, files, own = review_packet.build(self.root, self.base, 'HEAD', pr_body='결정 1 · R2 <!-- 결정 100 -->')
        self.assertEqual([10], own)
        self.assertEqual(['apps/payment/src/main/java/a/Holder.java', 'docs/note.md'], sorted(files))
        order = [packet.index(s) for s in ['# 리뷰 묶음', '## 3. 코드 규칙', '## 10. 열째', '- 1. 첫째',
                                           '### R2. 조회', '- ### R12. 보류', 'Holder.java', 'docs/note.md']]
        self.assertEqual(sorted(order), order)
        self.assertNotIn('## 1. 첫째', packet)
        self.assertNotIn('백째', packet)
        self.assertNotIn('1. `Holder`가 멈춘다', packet)
        self.assertNotIn('### R1. 접수', packet)
        self.assertNotIn('## 4. 모듈 책임', packet)

    def test_named_own_decision_is_carried_in_full(self):
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int w; }\n')
        self.commit('docs: 위치 (결정 spec-root)')
        packet, _, own = review_packet.build(self.root, self.base, 'HEAD', pr_body='결정 1 참고')
        self.assertEqual(['spec-root'], own)
        self.assertIn('## 이 PR의 결정(원문): spec-root', packet)
        self.assertIn('## 스펙 위치\n- 문제: 루트', packet)
        self.assertIn('- 1. 첫째', packet)

    def test_packet_over_the_cap_lists_documents_instead_of_their_diff(self):
        # 결정 packet-size-cap: 상한을 넘으면 문서 diff를 목록으로 바꾸고, 문서 diff의 R 번호는 세지 않는다.
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int v; }\n')
        self.write('specs/payment/design.md', ''.join('R2 링크 줄 %d\n' % i for i in range(400)))
        self.commit('docs: 큰 문서')
        small, _, _ = review_packet.build(self.root, self.base, 'HEAD', size_cap=10 ** 9)
        self.assertIn('R2 링크 줄 399', small)
        self.assertIn('### R2. 조회', small)
        self.assertNotIn('크기 상한', small)
        packet, files, _ = review_packet.build(self.root, self.base, 'HEAD', size_cap=2000)
        self.assertIn('specs/payment/design.md', files)
        self.assertIn('크기 상한', packet)
        self.assertIn('- specs/payment/design.md (+400 -0)', packet)
        self.assertNotIn('R2 링크 줄', packet)
        self.assertNotIn('### R2. 조회', packet)
        self.assertIn('int v', packet)

    def test_packet_over_the_reviewer_input_cap_also_lists_deleted_files(self):
        # 결정 packet-deleted-files: 문서를 목록으로 바꾼 뒤에도 리뷰어 입력 한도를 넘으면 통째로 지운 파일의 diff를 목록으로 바꾼다.
        self.write('apps/payment/src/main/java/a/Gone.java', ''.join('class Gone%d {}\n' % i for i in range(400)))
        self.commit('feat: 지울 파일')
        base = self.git('rev-parse', 'HEAD').strip()
        self.git('rm', '-q', 'apps/payment/src/main/java/a/Gone.java')
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int v; }\n')
        self.commit('chore: 삭제')
        full, _, _ = review_packet.build(self.root, base, 'HEAD')
        self.assertIn('-class Gone399 {}', full)
        self.assertNotIn('목록으로 바꾼 삭제 파일', full)
        # 문서만 줄이면 되는 크기에서는 삭제 파일 diff를 그대로 둔다.
        docs_only, _, _ = review_packet.build(self.root, base, 'HEAD', size_cap=2000)
        self.assertIn('-class Gone399 {}', docs_only)
        packet, files, _ = review_packet.build(self.root, base, 'HEAD', size_cap=2000, input_cap=2000)
        self.assertIn('apps/payment/src/main/java/a/Gone.java', files)
        self.assertIn('- apps/payment/src/main/java/a/Gone.java (+0 -400)', packet)
        self.assertNotIn('class Gone399', packet)
        self.assertIn('int v', packet)
        self.assertIn('결정 packet-deleted-files', packet)

    def test_packet_names_the_resolved_head_it_was_built_from(self):
        # 리뷰 1 R1(PR #272): cross_review.py가 리뷰한 커밋으로 적을 값. 이름(HEAD)이 아니라 풀린 커밋이다.
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int v; }\n')
        self.commit('feat: 변경')
        head = self.git('rev-parse', 'HEAD').strip()
        packet, _, _ = review_packet.build(self.root, self.base, 'HEAD')
        self.assertIn('\n리뷰 대상 커밋: ' + head + '\n', packet)
        self.assertEqual(head, review_packet.target_commit(packet))
        self.assertIsNone(review_packet.target_commit('+리뷰 대상 커밋: ' + head + '\n 리뷰 대상 커밋: ' + head + '\n'))

    def test_rereview_1_head_is_resolved_once_before_anything_is_read(self):
        # 재리뷰 1 R1(PR #272): 묶음을 만드는 사이 HEAD가 움직여도 diff·기준 문서·대상 커밋이 같은 커밋을 가리킨다.
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int v; }\n')
        self.commit('feat: A')
        first = self.git('rev-parse', 'HEAD').strip()
        real, moved = review_packet.git, []

        def moving(root, *args):
            output = real(root, *args)
            if args[0] == 'diff' and not moved:
                moved.append(True)
                self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int later; }\n')
                self.commit('feat: B')
            return output
        review_packet.git = moving
        try:
            packet, _, _ = review_packet.build(self.root, self.base, 'HEAD')
        finally:
            review_packet.git = real
        self.assertTrue(moved)
        self.assertEqual(first, review_packet.target_commit(packet))
        self.assertIn('int v', packet)
        self.assertNotIn('int later', packet)

    def test_reading_guide_is_carried_as_a_claim_to_verify_and_nothing_else_from_the_body(self):
        """결정 pr-reading-guide: 기계적 변경으로 분류한 것이 맞는지 교차 리뷰가 본다. 본문의 다른 설명은 넘기지 않는다."""
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int x; }\n')
        self.commit('fix: 보류')
        body = ('## 계획과 구현\n\n구현한 쪽의 결론\n\n'
                '## 읽는 순서\n\n<!-- 안내 주석 -->\n- 훑어봐도 되는 것(기계적 변경): `Holder.java`\n\n'
                '## 검증\n\n통과했다\n')
        packet, _, _ = review_packet.build(self.root, self.base, 'HEAD', pr_body=body)
        self.assertIn(review_packet.GUIDE_HEADING, packet)
        self.assertIn('- 훑어봐도 되는 것(기계적 변경): `Holder.java`', packet)
        self.assertLess(packet.index(review_packet.GUIDE_HEADING), packet.index('## diff'))
        for absent in ('구현한 쪽의 결론', '통과했다', '안내 주석'):
            self.assertNotIn(absent, packet)
        self.assertIn('pr-reading-guide', review_packet.INSTRUCTIONS)

    def test_r2_the_guide_is_the_section_the_gate_checks_not_an_example_in_a_code_fence(self):
        """PR #297 R2: 코드 블록 안의 `## 읽는 순서` 예시가 앞에 있어도 실제 절을 싣는다."""
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int x; }\n')
        self.commit('fix: 보류')
        body = ('## 계획과 구현\n\n```markdown\n## 읽는 순서\n\n- 예시일 뿐\n```\n\n'
                '## 읽는 순서\n\n- 먼저 읽을 것: `Holder.java`\n\n## 검증\n')
        packet, _, _ = review_packet.build(self.root, self.base, 'HEAD', pr_body=body)
        self.assertIn('- 먼저 읽을 것: `Holder.java`', packet)
        self.assertNotIn('예시일 뿐', packet)

    def test_packet_without_a_reading_guide_has_no_guide_heading(self):
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int x; }\n')
        self.commit('fix: 보류')
        for body in ('', '## 읽는 순서\n\n<!-- 안내 주석 -->\n\n## 검증\n'):
            with self.subTest(body=body):
                packet, _, _ = review_packet.build(self.root, self.base, 'HEAD', pr_body=body)
                self.assertNotIn(review_packet.GUIDE_HEADING, packet)

    def test_rereview_only_carries_the_new_commits_and_previous_findings(self):
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int x; }\n')
        self.commit('first')
        reviewed = self.git('rev-parse', 'HEAD').strip()
        self.write('apps/payment/src/main/java/a/Other.java', 'class Other {}\n')
        self.commit('second')
        packet, files, _ = review_packet.build(self.root, self.base, 'HEAD', since=reviewed, previous='R1 high x')
        self.assertEqual(['apps/payment/src/main/java/a/Other.java'], files)
        self.assertIn('## 이전 리뷰 지적', packet)
        self.assertIn('R1 high x', packet)
        self.assertNotIn('int x', packet)

    def test_a_rename_keeps_both_paths_in_one_block(self):
        # 리뷰 1: 이름 변경이 새 파일 추가로 바뀌어 옛 경로 삭제가 빠지지 않는다.
        self.git('mv', 'apps/payment/src/main/java/a/Holder.java', 'apps/payment/src/main/java/a/Keeper.java')
        self.commit('rename')
        packet, files, _ = review_packet.build(self.root, self.base, 'HEAD')
        self.assertEqual(['apps/payment/src/main/java/a/Keeper.java'], files)
        self.assertIn('rename from apps/payment/src/main/java/a/Holder.java', packet)
        self.assertNotIn('new file mode', packet)

    def test_reference_documents_come_from_the_reviewed_revision(self):
        # 리뷰 3: --head로 다른 판을 리뷰하면 결정·AGENTS·요구사항도 그 판에서 읽는다.
        self.write('docs/decisions.md', DECISIONS.replace('## 100. 백째', '## 7. 일곱째\n- 문제: 칠\n\n## 100. 백째'))
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int z; }\n')
        self.commit('fix: 일곱 (결정 7)')
        reviewed = self.git('rev-parse', 'HEAD').strip()
        self.write('docs/decisions.md', DECISIONS)
        packet, _, own = review_packet.build(self.root, self.base, reviewed)
        self.assertEqual([7], own)
        self.assertIn('## 7. 일곱째', packet)

    def test_main_writes_the_packet_and_requires_since_for_previous(self):
        out = self.root / 'packet.md'
        self.write('apps/payment/src/main/java/a/Holder.java', 'class Holder { int y; }\n')
        self.commit('change')
        self.assertEqual(0, review_packet.main(['--root', str(self.root), '--base', self.base, '--out', str(out)]))
        self.assertTrue(out.read_text(encoding='utf-8').startswith('# 리뷰 묶음'))
        with self.assertRaises(SystemExit):
            review_packet.main(['--root', str(self.root), '--previous', str(out), '--out', str(out)])


if __name__ == '__main__':
    unittest.main()
