# Pipeline Observability and Fault Recovery Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/pipeline-quality-overhaul/2026-12-07-pipeline-observability-and-recovery.md`
**Focal issue:** #1314 — Pipeline observability and fault recovery
**Issue group:** #1314

**Goal:** Harden the cognitive extraction pipeline with structured JSON-line progress events, enhanced manifest tracking, 5-layer fault recovery, and defensive None-handling utilities.

**Architecture:** Two new shared modules (`pipeline_events.py`, `pipeline_safety.py`) provide the event emitter and safety utilities. `pipeline_state.py` gains sub-step tracking in the manifest. Each LLM-calling script (`enrich_cognitive.py`, `extract_structure.py`) gets retry/skip wrappers. `run_pipeline.sh` gains `--restart-from`, `--retry-failed` CLI flags and PIPESTATUS fix.

**Tech Stack:** Python 3.14, pytest, Anthropic SDK, shell (bash)

**Cross-repo:** The spec lives in `casehubio/neocortex`. The implementation target is `casehub-mosaic/examples/cognitive-workbench/scripts/`. All file paths below are relative to `/Users/mdproctor/claude/casehub/casehub-mosaic/examples/cognitive-workbench/scripts/`.

## Global Constraints

- Python 3.14 (venv at `scripts/.venv`)
- No new dependencies — only stdlib + anthropic SDK already in requirements.txt
- All JSON output uses `atomic_write` (write-to-temp, rename) — never partial writes
- Patterns must be Java-portable — this pipeline is a prototype; the target is migration to Java

---

## Batch 1: Safety and Events Foundation

### Task 1: Create `pipeline_safety.py` — defensive utilities and retry decorator

**Files:**
- Create: `pipeline_safety.py`
- Create: `test_pipeline_safety.py`

**Interfaces:**
- Produces:
  - `safe_list(data: dict, key: str) -> list` — returns `data.get(key) or []`
  - `safe_dict(data: dict, key: str) -> dict` — returns `data.get(key) or {}`
  - `safe_str(data: dict, key: str, default: str = '') -> str` — returns `data.get(key) or default`
  - `class NoneResponseError(Exception)` — raised when LLM returns None
  - `def retry(fn, max_attempts=3, backoff=(2, 5, 10), retryable=(Exception,)) -> result` — retry wrapper with exponential backoff; raises `RetryExhausted` after all attempts

- [ ] **Step 1: Write failing tests for safe_list / safe_dict / safe_str**

```python
# test_pipeline_safety.py
import pytest
from pipeline_safety import safe_list, safe_dict, safe_str, NoneResponseError, retry, RetryExhausted


class TestSafeList:
    def test_key_present_with_list(self):
        assert safe_list({'a': [1, 2]}, 'a') == [1, 2]

    def test_key_absent(self):
        assert safe_list({}, 'a') == []

    def test_key_present_but_none(self):
        assert safe_list({'a': None}, 'a') == []

    def test_key_present_but_false(self):
        assert safe_list({'a': False}, 'a') == []

    def test_key_present_empty_list(self):
        assert safe_list({'a': []}, 'a') == []


class TestSafeDict:
    def test_key_present_with_dict(self):
        assert safe_dict({'a': {'x': 1}}, 'a') == {'x': 1}

    def test_key_absent(self):
        assert safe_dict({}, 'a') == {}

    def test_key_present_but_none(self):
        assert safe_dict({'a': None}, 'a') == {}


class TestSafeStr:
    def test_key_present(self):
        assert safe_str({'a': 'hello'}, 'a') == 'hello'

    def test_key_absent(self):
        assert safe_str({}, 'a') == ''

    def test_key_present_but_none(self):
        assert safe_str({'a': None}, 'a') == ''

    def test_custom_default(self):
        assert safe_str({'a': None}, 'a', 'fallback') == 'fallback'


class TestNoneResponseError:
    def test_is_exception(self):
        assert issubclass(NoneResponseError, Exception)

    def test_message(self):
        err = NoneResponseError("LLM returned None")
        assert str(err) == "LLM returned None"
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `cd /Users/mdproctor/claude/casehub/casehub-mosaic/examples/cognitive-workbench/scripts && .venv/bin/python3 -m pytest test_pipeline_safety.py -v`
Expected: FAIL — `ModuleNotFoundError: No module named 'pipeline_safety'`

- [ ] **Step 3: Implement safe_list, safe_dict, safe_str, NoneResponseError**

```python
# pipeline_safety.py
"""Defensive utilities for LLM pipeline scripts.

The root cause of pipeline crashes is explicit None in LLM-returned dicts.
dict.get(key, default) does NOT protect against explicit None — it only
provides a default when the key is ABSENT. These utilities handle both.
"""


class NoneResponseError(Exception):
    """Raised when an LLM returns a syntactically valid response that parses to None."""


class RetryExhausted(Exception):
    """Raised when all retry attempts have been exhausted."""

    def __init__(self, message, attempts, last_error):
        super().__init__(message)
        self.attempts = attempts
        self.last_error = last_error


def safe_list(data: dict, key: str) -> list:
    return data.get(key) or []


def safe_dict(data: dict, key: str) -> dict:
    return data.get(key) or {}


def safe_str(data: dict, key: str, default: str = '') -> str:
    return data.get(key) or default
```

- [ ] **Step 4: Run tests to verify safe_list / safe_dict / safe_str pass**

Run: `cd /Users/mdproctor/claude/casehub/casehub-mosaic/examples/cognitive-workbench/scripts && .venv/bin/python3 -m pytest test_pipeline_safety.py -v -k "not Retry"`
Expected: PASS

- [ ] **Step 5: Write failing tests for retry**

Add to `test_pipeline_safety.py`:

```python
import time


class TestRetry:
    def test_succeeds_first_try(self):
        calls = []
        def fn():
            calls.append(1)
            return 'ok'
        assert retry(fn) == 'ok'
        assert len(calls) == 1

    def test_succeeds_on_second_try(self):
        attempt = [0]
        def fn():
            attempt[0] += 1
            if attempt[0] < 2:
                raise ValueError("transient")
            return 'ok'
        assert retry(fn, backoff=(0, 0, 0), retryable=(ValueError,)) == 'ok'
        assert attempt[0] == 2

    def test_exhausts_retries(self):
        def fn():
            raise ValueError("always fails")
        with pytest.raises(RetryExhausted) as exc_info:
            retry(fn, max_attempts=3, backoff=(0, 0, 0), retryable=(ValueError,))
        assert exc_info.value.attempts == 3
        assert isinstance(exc_info.value.last_error, ValueError)

    def test_non_retryable_raises_immediately(self):
        attempt = [0]
        def fn():
            attempt[0] += 1
            raise TypeError("not retryable")
        with pytest.raises(TypeError):
            retry(fn, retryable=(ValueError,))
        assert attempt[0] == 1

    def test_none_response_error_is_retryable(self):
        attempt = [0]
        def fn():
            attempt[0] += 1
            if attempt[0] < 3:
                raise NoneResponseError("null")
            return 'ok'
        assert retry(fn, backoff=(0, 0, 0), retryable=(NoneResponseError,)) == 'ok'
        assert attempt[0] == 3
```

- [ ] **Step 6: Implement retry**

Add to `pipeline_safety.py`:

```python
import time


def retry(fn, max_attempts=3, backoff=(2, 5, 10), retryable=(Exception,)):
    last_error = None
    for attempt in range(1, max_attempts + 1):
        try:
            return fn()
        except retryable as e:
            last_error = e
            if attempt < max_attempts:
                delay = backoff[min(attempt - 1, len(backoff) - 1)]
                time.sleep(delay)
        except Exception:
            raise
    raise RetryExhausted(
        f"Failed after {max_attempts} attempts: {last_error}",
        attempts=max_attempts,
        last_error=last_error,
    )
```

- [ ] **Step 7: Run all tests**

Run: `cd /Users/mdproctor/claude/casehub/casehub-mosaic/examples/cognitive-workbench/scripts && .venv/bin/python3 -m pytest test_pipeline_safety.py -v`
Expected: all PASS

- [ ] **Step 8: Commit**

```bash
git -C /Users/mdproctor/claude/casehub/casehub-mosaic add examples/cognitive-workbench/scripts/pipeline_safety.py examples/cognitive-workbench/scripts/test_pipeline_safety.py
git -C /Users/mdproctor/claude/casehub/casehub-mosaic commit -m "feat: add pipeline_safety.py — defensive None-handling and retry Refs casehubio/neocortex#1314"
```

### Task 2: Create `pipeline_events.py` — structured JSON-line event emitter

**Files:**
- Create: `pipeline_events.py`
- Create: `test_pipeline_events.py`

**Interfaces:**
- Produces:
  - `class PipelineEventEmitter` — append-only JSON-line writer to `progress.jsonl`
    - `__init__(self, output_dir: str)` — opens `progress.jsonl` for append
    - `emit(self, event: str, **kwargs)` — writes one JSON line with timestamp
    - `pipeline_start(self, source: str, output_dir: str, mode: str, max_passes: int)`
    - `pass_start(self, pass_n: int)`
    - `step_start(self, step: str, items_total: int | None = None)`
    - `item_start(self, index: int, total: int, item_id: str, label: str)`
    - `item_complete(self, index: int, total: int, item_id: str, duration_ms: int, metrics: dict | None = None)`
    - `item_skip(self, index: int, total: int, item_id: str, reason: str)`
    - `item_error(self, index: int, total: int, item_id: str, error_class: str, message: str, retryable: bool)`
    - `item_retry(self, index: int, total: int, item_id: str, attempt: int, max_attempts: int)`
    - `step_complete(self, step: str, total: int, successes: int, skips: int, errors: int, duration_ms: int)`
    - `pass_complete(self, pass_n: int, new_memories: int, new_entities: int, new_edges: int)`
    - `converged(self, total_passes: int)`
    - `pipeline_complete(self, total_duration_ms: int, summary: dict)`
    - `pipeline_error(self, error_class: str, message: str, last_step: str | None = None)`
    - `close(self)`

- [ ] **Step 1: Write failing tests for PipelineEventEmitter**

```python
# test_pipeline_events.py
import json
import os
import pytest

from pipeline_events import PipelineEventEmitter


class TestPipelineEventEmitter:
    def test_creates_progress_file(self, tmp_path):
        emitter = PipelineEventEmitter(str(tmp_path))
        emitter.pipeline_start('source.md', str(tmp_path), 'fixed-point', 5)
        emitter.close()
        assert os.path.exists(tmp_path / 'progress.jsonl')

    def test_pipeline_start_event(self, tmp_path):
        emitter = PipelineEventEmitter(str(tmp_path))
        emitter.pipeline_start('source.md', str(tmp_path), 'fixed-point', 5)
        emitter.close()
        with open(tmp_path / 'progress.jsonl') as f:
            event = json.loads(f.readline())
        assert event['event'] == 'pipeline_start'
        assert event['source'] == 'source.md'
        assert event['mode'] == 'fixed-point'
        assert 'ts' in event

    def test_item_lifecycle(self, tmp_path):
        emitter = PipelineEventEmitter(str(tmp_path))
        emitter.item_start(1, 10, 'p-001', 'Test passage...')
        emitter.item_complete(1, 10, 'p-001', duration_ms=1234, metrics={'pad_present': True})
        emitter.close()
        with open(tmp_path / 'progress.jsonl') as f:
            lines = f.readlines()
        start = json.loads(lines[0])
        complete = json.loads(lines[1])
        assert start['event'] == 'item_start'
        assert start['item']['index'] == 1
        assert start['item']['total'] == 10
        assert start['item']['id'] == 'p-001'
        assert complete['event'] == 'item_complete'
        assert complete['duration_ms'] == 1234
        assert complete['metrics']['pad_present'] is True

    def test_item_error_event(self, tmp_path):
        emitter = PipelineEventEmitter(str(tmp_path))
        emitter.item_error(5, 10, 'p-005', 'NoneResponseError', 'LLM returned None', retryable=True)
        emitter.close()
        with open(tmp_path / 'progress.jsonl') as f:
            event = json.loads(f.readline())
        assert event['event'] == 'item_error'
        assert event['error']['error_class'] == 'NoneResponseError'
        assert event['error']['retryable'] is True

    def test_item_retry_event(self, tmp_path):
        emitter = PipelineEventEmitter(str(tmp_path))
        emitter.item_retry(5, 10, 'p-005', attempt=2, max_attempts=3)
        emitter.close()
        with open(tmp_path / 'progress.jsonl') as f:
            event = json.loads(f.readline())
        assert event['event'] == 'item_retry'
        assert event['retry']['attempt'] == 2
        assert event['retry']['max_attempts'] == 3

    def test_step_complete_event(self, tmp_path):
        emitter = PipelineEventEmitter(str(tmp_path))
        emitter.step_complete('enrich_cognitive', total=100, successes=95, skips=3, errors=2, duration_ms=120000)
        emitter.close()
        with open(tmp_path / 'progress.jsonl') as f:
            event = json.loads(f.readline())
        assert event['event'] == 'step_complete'
        assert event['step'] == 'enrich_cognitive'
        assert event['stats']['total'] == 100
        assert event['stats']['errors'] == 2

    def test_item_skip_event(self, tmp_path):
        emitter = PipelineEventEmitter(str(tmp_path))
        emitter.item_skip(3, 10, 'p-003', reason='already processed')
        emitter.close()
        with open(tmp_path / 'progress.jsonl') as f:
            event = json.loads(f.readline())
        assert event['event'] == 'item_skip'
        assert event['reason'] == 'already processed'

    def test_multiple_events_append(self, tmp_path):
        emitter = PipelineEventEmitter(str(tmp_path))
        emitter.pass_start(1)
        emitter.step_start('chunk', items_total=50)
        emitter.step_start('enrich', items_total=None)
        emitter.close()
        with open(tmp_path / 'progress.jsonl') as f:
            lines = f.readlines()
        assert len(lines) == 3

    def test_converged_event(self, tmp_path):
        emitter = PipelineEventEmitter(str(tmp_path))
        emitter.converged(total_passes=3)
        emitter.close()
        with open(tmp_path / 'progress.jsonl') as f:
            event = json.loads(f.readline())
        assert event['event'] == 'converged'
        assert event['total_passes'] == 3
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `cd /Users/mdproctor/claude/casehub/casehub-mosaic/examples/cognitive-workbench/scripts && .venv/bin/python3 -m pytest test_pipeline_events.py -v`
Expected: FAIL — `ModuleNotFoundError: No module named 'pipeline_events'`

- [ ] **Step 3: Implement PipelineEventEmitter**

```python
# pipeline_events.py
"""Structured JSON-line event emitter for pipeline observability.

Every pipeline operation emits events to progress.jsonl (append-only).
Events are the pipeline's audit trail and a UI's data source. Each line
is a self-contained JSON object — no parsing state required.
"""

import json
import os
import time
from datetime import datetime, timezone


class PipelineEventEmitter:
    def __init__(self, output_dir: str):
        self._path = os.path.join(output_dir, 'progress.jsonl')
        os.makedirs(output_dir, exist_ok=True)
        self._file = open(self._path, 'a')

    def emit(self, event: str, **kwargs):
        record = {
            'ts': datetime.now(timezone.utc).isoformat(),
            'event': event,
            **kwargs,
        }
        self._file.write(json.dumps(record) + '\n')
        self._file.flush()

    def pipeline_start(self, source: str, output_dir: str, mode: str, max_passes: int):
        self.emit('pipeline_start', source=source, output_dir=output_dir, mode=mode, max_passes=max_passes)

    def pass_start(self, pass_n: int):
        self.emit('pass_start', **{'pass': pass_n})

    def step_start(self, step: str, items_total: int | None = None):
        self.emit('step_start', step=step, items_total=items_total)

    def item_start(self, index: int, total: int, item_id: str, label: str):
        self.emit('item_start', item={'index': index, 'total': total, 'id': item_id, 'label': label[:80]})

    def item_complete(self, index: int, total: int, item_id: str, duration_ms: int, metrics: dict | None = None):
        self.emit('item_complete', item={'index': index, 'total': total, 'id': item_id},
                  duration_ms=duration_ms, metrics=metrics or {})

    def item_skip(self, index: int, total: int, item_id: str, reason: str):
        self.emit('item_skip', item={'index': index, 'total': total, 'id': item_id}, reason=reason)

    def item_error(self, index: int, total: int, item_id: str, error_class: str, message: str, retryable: bool):
        self.emit('item_error', item={'index': index, 'total': total, 'id': item_id},
                  error={'error_class': error_class, 'message': message, 'retryable': retryable})

    def item_retry(self, index: int, total: int, item_id: str, attempt: int, max_attempts: int):
        self.emit('item_retry', item={'index': index, 'total': total, 'id': item_id},
                  retry={'attempt': attempt, 'max_attempts': max_attempts})

    def step_complete(self, step: str, total: int, successes: int, skips: int, errors: int, duration_ms: int):
        self.emit('step_complete', step=step,
                  stats={'total': total, 'successes': successes, 'skips': skips, 'errors': errors},
                  duration_ms=duration_ms)

    def pass_complete(self, pass_n: int, new_memories: int, new_entities: int, new_edges: int):
        self.emit('pass_complete', **{'pass': pass_n},
                  new_memories=new_memories, new_entities=new_entities, new_edges=new_edges)

    def converged(self, total_passes: int):
        self.emit('converged', total_passes=total_passes)

    def pipeline_complete(self, total_duration_ms: int, summary: dict):
        self.emit('pipeline_complete', total_duration_ms=total_duration_ms, summary=summary)

    def pipeline_error(self, error_class: str, message: str, last_step: str | None = None):
        self.emit('pipeline_error', error_class=error_class, message=message, last_step=last_step)

    def close(self):
        if self._file and not self._file.closed:
            self._file.close()
```

- [ ] **Step 4: Run all tests**

Run: `cd /Users/mdproctor/claude/casehub/casehub-mosaic/examples/cognitive-workbench/scripts && .venv/bin/python3 -m pytest test_pipeline_events.py -v`
Expected: all PASS

- [ ] **Step 5: Commit**

```bash
git -C /Users/mdproctor/claude/casehub/casehub-mosaic add examples/cognitive-workbench/scripts/pipeline_events.py examples/cognitive-workbench/scripts/test_pipeline_events.py
git -C /Users/mdproctor/claude/casehub/casehub-mosaic commit -m "feat: add pipeline_events.py — structured JSON-line event emitter Refs casehubio/neocortex#1314"
```

## Batch 2: Manifest Enhancement and Core Script Instrumentation

### Task 3: Enhance `pipeline_state.py` with sub-step tracking

**Files:**
- Modify: `pipeline_state.py`
- Modify: `test_pipeline_state.py`

**Interfaces:**
- Consumes: `atomic_write` from `pipeline_state.py` (existing)
- Produces (new methods on `PipelineManifest`):
  - `start_step(self, step: str, items_total: int)` — sets `current_step` block
  - `update_item(self, step: str, items_done: int, last_item_id: str)` — updates item progress within current_step
  - `record_item_error(self, item_id: str, error: str)` — appends to `current_step.errors`
  - `record_item_skip(self, item_id: str, reason: str)` — appends to `current_step.skipped`
  - `get_items_done(self, step: str) -> int` — returns how many items are done for resume
  - `get_skipped_items(self) -> list[dict]` — returns all skipped items across steps
  - `get_error_items(self) -> list[dict]` — returns all errored items across steps

- [ ] **Step 1: Write failing tests for new manifest methods**

Add to `test_pipeline_state.py`:

```python
class TestSubStepTracking:
    def test_start_step_sets_current_step(self, tmp_path):
        path = str(tmp_path / 'manifest.json')
        m = PipelineManifest(path)
        m.start_pass(1)
        m.start_step('enrich_cognitive', items_total=127)
        p = m.data['passes'][-1]
        assert p['current_step']['name'] == 'enrich_cognitive'
        assert p['current_step']['items_total'] == 127
        assert p['current_step']['items_done'] == 0
        assert 'started_at' in p['current_step']

    def test_update_item_increments_progress(self, tmp_path):
        path = str(tmp_path / 'manifest.json')
        m = PipelineManifest(path)
        m.start_pass(1)
        m.start_step('enrich_cognitive', items_total=127)
        m.update_item('enrich_cognitive', items_done=85, last_item_id='p-012')
        p = m.data['passes'][-1]
        assert p['current_step']['items_done'] == 85
        assert p['current_step']['last_item_id'] == 'p-012'

    def test_record_item_error(self, tmp_path):
        path = str(tmp_path / 'manifest.json')
        m = PipelineManifest(path)
        m.start_pass(1)
        m.start_step('enrich_cognitive', items_total=10)
        m.record_item_error('p-003', 'NoneResponseError: LLM returned None')
        p = m.data['passes'][-1]
        assert len(p['current_step']['errors']) == 1
        assert p['current_step']['errors'][0]['item_id'] == 'p-003'
        assert p['current_step']['items_errored'] == 1

    def test_record_item_skip(self, tmp_path):
        path = str(tmp_path / 'manifest.json')
        m = PipelineManifest(path)
        m.start_pass(1)
        m.start_step('enrich_cognitive', items_total=10)
        m.record_item_skip('p-005', 'retry exhausted')
        p = m.data['passes'][-1]
        assert len(p['current_step']['skipped']) == 1
        assert p['current_step']['skipped'][0]['item_id'] == 'p-005'

    def test_complete_step_clears_current_step(self, tmp_path):
        path = str(tmp_path / 'manifest.json')
        m = PipelineManifest(path)
        m.start_pass(1)
        m.start_step('enrich_cognitive', items_total=10)
        m.update_item('enrich_cognitive', items_done=10, last_item_id='p-010')
        m.complete_step('enrich_cognitive')
        p = m.data['passes'][-1]
        assert p['current_step'] is None
        assert 'enrich_cognitive' in p['steps_complete']

    def test_get_items_done_returns_progress(self, tmp_path):
        path = str(tmp_path / 'manifest.json')
        m = PipelineManifest(path)
        m.start_pass(1)
        m.start_step('enrich_cognitive', items_total=127)
        m.update_item('enrich_cognitive', items_done=85, last_item_id='p-012')
        assert m.get_items_done('enrich_cognitive') == 85

    def test_get_items_done_zero_for_unknown_step(self, tmp_path):
        path = str(tmp_path / 'manifest.json')
        m = PipelineManifest(path)
        m.start_pass(1)
        assert m.get_items_done('nonexistent') == 0

    def test_get_skipped_items_across_steps(self, tmp_path):
        path = str(tmp_path / 'manifest.json')
        m = PipelineManifest(path)
        m.start_pass(1)
        m.start_step('enrich_cognitive', items_total=10)
        m.record_item_skip('p-003', 'retry exhausted')
        m.complete_step('enrich_cognitive')
        m.start_step('extract_structure', items_total=10)
        m.record_item_skip('p-007', 'parse error')
        skipped = m.get_skipped_items()
        assert len(skipped) == 2

    def test_get_error_items(self, tmp_path):
        path = str(tmp_path / 'manifest.json')
        m = PipelineManifest(path)
        m.start_pass(1)
        m.start_step('enrich_cognitive', items_total=10)
        m.record_item_error('p-003', 'NoneResponseError')
        errors = m.get_error_items()
        assert len(errors) == 1
        assert errors[0]['item_id'] == 'p-003'

    def test_resume_reads_persisted_state(self, tmp_path):
        path = str(tmp_path / 'manifest.json')
        m = PipelineManifest(path)
        m.start_pass(1)
        m.start_step('enrich_cognitive', items_total=127)
        m.update_item('enrich_cognitive', items_done=85, last_item_id='p-012')

        m2 = PipelineManifest(path)
        assert m2.get_items_done('enrich_cognitive') == 85
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `cd /Users/mdproctor/claude/casehub/casehub-mosaic/examples/cognitive-workbench/scripts && .venv/bin/python3 -m pytest test_pipeline_state.py::TestSubStepTracking -v`
Expected: FAIL — `AttributeError: 'PipelineManifest' object has no attribute 'start_step'`

- [ ] **Step 3: Implement new manifest methods**

Add to `PipelineManifest` class in `pipeline_state.py`:

```python
import time as _time

# In PipelineManifest class:

    def start_step(self, step: str, items_total: int):
        p = self.data['passes'][-1]
        p['current_step'] = {
            'name': step,
            'started_at': _time.strftime('%Y-%m-%dT%H:%M:%SZ', _time.gmtime()),
            'items_done': 0,
            'items_total': items_total,
            'items_errored': 0,
            'last_item_id': None,
            'errors': [],
            'skipped': [],
        }
        self.save()

    def update_item(self, step: str, items_done: int, last_item_id: str):
        p = self.data['passes'][-1]
        cs = p.get('current_step')
        if cs and cs['name'] == step:
            cs['items_done'] = items_done
            cs['last_item_id'] = last_item_id
            self.save()

    def record_item_error(self, item_id: str, error: str):
        p = self.data['passes'][-1]
        cs = p.get('current_step')
        if cs:
            cs['errors'].append({
                'item_id': item_id,
                'error': error,
                'ts': _time.strftime('%Y-%m-%dT%H:%M:%SZ', _time.gmtime()),
            })
            cs['items_errored'] = len(cs['errors'])
            self.save()

    def record_item_skip(self, item_id: str, reason: str):
        p = self.data['passes'][-1]
        cs = p.get('current_step')
        if cs:
            cs['skipped'].append({
                'item_id': item_id,
                'reason': reason,
                'ts': _time.strftime('%Y-%m-%dT%H:%M:%SZ', _time.gmtime()),
            })
            self.save()

    def get_items_done(self, step: str) -> int:
        if not self.data['passes']:
            return 0
        p = self.data['passes'][-1]
        cs = p.get('current_step')
        if cs and cs['name'] == step:
            return cs['items_done']
        return 0

    def get_skipped_items(self) -> list:
        result = []
        for p in self.data['passes']:
            cs = p.get('current_step')
            if cs and cs.get('skipped'):
                for s in cs['skipped']:
                    result.append({**s, 'step': cs['name'], 'pass': p['pass']})
        return result

    def get_error_items(self) -> list:
        result = []
        for p in self.data['passes']:
            cs = p.get('current_step')
            if cs and cs.get('errors'):
                for e in cs['errors']:
                    result.append({**e, 'step': cs['name'], 'pass': p['pass']})
        return result
```

- [ ] **Step 4: Run all pipeline_state tests**

Run: `cd /Users/mdproctor/claude/casehub/casehub-mosaic/examples/cognitive-workbench/scripts && .venv/bin/python3 -m pytest test_pipeline_state.py -v`
Expected: all PASS (new + existing)

- [ ] **Step 5: Commit**

```bash
git -C /Users/mdproctor/claude/casehub/casehub-mosaic add examples/cognitive-workbench/scripts/pipeline_state.py examples/cognitive-workbench/scripts/test_pipeline_state.py
git -C /Users/mdproctor/claude/casehub/casehub-mosaic commit -m "feat: enhance manifest with sub-step tracking Refs casehubio/neocortex#1314"
```

### Task 4: Wire retry, skip, and events into `enrich_cognitive.py`

**Files:**
- Modify: `enrich_cognitive.py`

**Interfaces:**
- Consumes:
  - `retry(fn, ...)` from `pipeline_safety`
  - `NoneResponseError`, `RetryExhausted` from `pipeline_safety`
  - `safe_list(data, key)`, `safe_dict(data, key)` from `pipeline_safety`
  - `PipelineEventEmitter` from `pipeline_events`
  - `PipelineManifest.start_step()`, `.update_item()`, `.record_item_error()`, `.record_item_skip()` from `pipeline_state`

- [ ] **Step 1: Add imports**

At top of `enrich_cognitive.py`, add:

```python
from pipeline_safety import safe_list, safe_dict, safe_str, retry, NoneResponseError, RetryExhausted
from pipeline_events import PipelineEventEmitter
```

- [ ] **Step 2: Wrap `enrich_single_memory` with retry and None detection**

Replace the existing `enrich_single_memory` function body to raise `NoneResponseError` when the LLM response parses to None, and wrap the call site with retry:

```python
def enrich_single_memory(client, passage_text, memory):
    """Apply cognitive checklist to one memory."""
    mem_type = memory.get('event_type', memory.get('domain', 'experience'))
    user_prompt = f"""Context:

{passage_text}

---

Memory to enrich ({mem_type}):
{memory['text']}

Apply the cognitive enrichment checklist to this memory.
Respond with a single JSON object (not wrapped in "enrichments")."""

    response = client.messages.create(
        model=model_id(),
        max_tokens=4096,
        system=CHECKLIST_PROMPT,
        messages=[{'role': 'user', 'content': user_prompt}],
    )
    text = response.content[0].text
    start = text.find('{')
    end = text.rfind('}') + 1
    if start < 0 or end <= start:
        raise NoneResponseError("LLM returned unparseable response")
    result = json.loads(text[start:end])
    if result is None:
        raise NoneResponseError("LLM response parsed to None")
    return result
```

- [ ] **Step 3: Replace `.get(key, [])` / `.get(key, {})` with safe_ equivalents in `validate_enrichment`**

In `validate_enrichment`, replace:

```python
    pad = safe_dict(enrichment, 'pad')
    # ...
    for emo in safe_list(enrichment, 'occ_emotions'):
    # ...
    sec = safe_dict(enrichment, 'sec')
```

- [ ] **Step 4: Wire retry/skip into `run_normal` processing loop**

Replace the per-item processing in `run_normal` (the `for global_idx, mem in mem_pairs:` loop) with:

```python
    import time as _time

    for pid, mem_pairs in memories_by_passage.items():
        passage = passages_by_id.get(pid)
        if not passage:
            continue

        for global_idx, mem in mem_pairs:
            processed += 1
            mem_id = pid
            print(f"  [{processed}/{total_memories}] {pid}: {mem['text'][:50]}...")

            if emitter:
                emitter.item_start(processed, total_memories, mem_id, mem['text'][:80])

            t0 = _time.monotonic()
            try:
                enrichment = retry(
                    lambda: enrich_single_memory(client, passage['text'], mem),
                    max_attempts=3,
                    backoff=(2, 5, 10),
                    retryable=(NoneResponseError, anthropic.APIError, anthropic.APITimeoutError),
                )
                valid, errors = validate_enrichment(enrichment)
                if valid:
                    apply_enrichment(enriched_memories[global_idx], enrichment)
                    enrichment_count += 1
                    duration = int((_time.monotonic() - t0) * 1000)
                    if emitter:
                        emitter.item_complete(processed, total_memories, mem_id, duration_ms=duration)
                else:
                    if emitter:
                        emitter.item_error(processed, total_memories, mem_id,
                                           'ValidationError', '; '.join(errors), retryable=False)
            except RetryExhausted as e:
                duration = int((_time.monotonic() - t0) * 1000)
                print(f"    SKIPPED (retry exhausted): {e}", file=sys.stderr)
                skipped_items.append({'item_id': mem_id, 'error': str(e)})
                if emitter:
                    emitter.item_error(processed, total_memories, mem_id,
                                       type(e.last_error).__name__, str(e.last_error), retryable=False)
                continue
            except Exception as e:
                print(f"    Warning: enrichment failed: {e}", file=sys.stderr)
                if emitter:
                    emitter.item_error(processed, total_memories, mem_id,
                                       type(e).__name__, str(e), retryable=False)
                continue

            # Checkpoint after each item
            output = {
                'stats': {
                    'total_memories': len(enriched_memories),
                    'enriched': enrichment_count,
                    'coverage_pct': round(enrichment_count / max(len(enriched_memories), 1) * 100, 1),
                },
                'subject': structure.get('subject') or passages_data.get('subject', ''),
                'entities': safe_list(structure, 'entities'),
                'edges': safe_list(structure, 'edges'),
                'memories': enriched_memories,
            }
            atomic_write(args.output, output)
            time.sleep(0.2)
```

Also add `import anthropic` at the top and initialise `skipped_items = []` and optionally `emitter = None` at the start of `run_normal`. Accept `--events-dir` as an optional CLI arg to enable event emission.

- [ ] **Step 5: Add `--events-dir` argument to argparse**

In the `main` section at the bottom of `enrich_cognitive.py`, add:

```python
parser.add_argument('--events-dir', help='Directory for progress.jsonl event log')
```

And create the emitter in `run_normal` / `run_backfill`:

```python
emitter = PipelineEventEmitter(args.events_dir) if getattr(args, 'events_dir', None) else None
```

- [ ] **Step 6: Print skip summary at end of `run_normal`**

After the main loop, before `print_coverage`, add:

```python
    if skipped_items:
        print(f"\n  SKIPPED ITEMS ({len(skipped_items)}):")
        for s in skipped_items:
            print(f"    {s['item_id']}: {s['error']}")
```

- [ ] **Step 7: Commit**

```bash
git -C /Users/mdproctor/claude/casehub/casehub-mosaic add examples/cognitive-workbench/scripts/enrich_cognitive.py
git -C /Users/mdproctor/claude/casehub/casehub-mosaic commit -m "feat: wire retry/skip/events into enrich_cognitive.py Refs casehubio/neocortex#1314"
```

### Task 5: Wire retry, skip, and events into `extract_structure.py`

**Files:**
- Modify: `extract_structure.py`

**Interfaces:**
- Consumes: same as Task 4 — `retry`, `NoneResponseError`, `RetryExhausted`, `safe_list`, `safe_dict`, `PipelineEventEmitter`

- [ ] **Step 1: Add imports**

```python
from pipeline_safety import safe_list, safe_dict, retry, NoneResponseError, RetryExhausted
from pipeline_events import PipelineEventEmitter
```

- [ ] **Step 2: Identify and wrap the LLM call sites**

`extract_structure.py` makes 3 LLM calls per passage (entities, edges, memories). Find each `client.messages.create(...)` call and wrap the JSON parsing to raise `NoneResponseError` on None, similar to Task 4 Step 2. The pattern is the same — check that the parsed JSON is not None.

- [ ] **Step 3: Replace `.get(key, [])` with `safe_list` throughout**

Replace all instances of `.get('entities', [])`, `.get('edges', [])`, `.get('memories', [])`, `.get('standalone', [])`, `.get('source_passages', [])` with the corresponding `safe_list` calls.

- [ ] **Step 4: Wrap the per-passage loop with retry/skip**

The main processing loop iterates over passages. Wrap each passage's LLM calls with retry, and add skip-on-failure so a single passage failure doesn't crash the entire extraction:

```python
for idx, passage in enumerate(passages):
    processed += 1
    pid = passage['id']
    try:
        result = retry(
            lambda p=passage: extract_passage(client, p, nlp_lookup, gap_lookup),
            max_attempts=3,
            backoff=(2, 5, 10),
            retryable=(NoneResponseError, anthropic.APIError, anthropic.APITimeoutError),
        )
        # merge result into structure...
    except RetryExhausted as e:
        print(f"    SKIPPED {pid}: {e}", file=sys.stderr)
        skipped_items.append({'item_id': pid, 'error': str(e)})
        continue
```

- [ ] **Step 5: Add `--events-dir` CLI argument and emit events**

Same pattern as Task 4: add `--events-dir` arg, create emitter, emit `item_start`/`item_complete`/`item_error` events in the per-passage loop.

- [ ] **Step 6: Commit**

```bash
git -C /Users/mdproctor/claude/casehub/casehub-mosaic add examples/cognitive-workbench/scripts/extract_structure.py
git -C /Users/mdproctor/claude/casehub/casehub-mosaic commit -m "feat: wire retry/skip/events into extract_structure.py Refs casehubio/neocortex#1314"
```

## Batch 3: Shell Pipeline and Safe-Coding Sweep

### Task 6: Update `run_pipeline.sh` with recovery flags and PIPESTATUS fix

**Files:**
- Modify: `run_pipeline.sh`

- [ ] **Step 1: Add `--restart-from` and `--retry-failed` CLI flags**

In the argument parsing section, add:

```bash
RESTART_FROM=""
RETRY_FAILED=false

# In the while loop:
        --restart-from) RESTART_FROM="$2"; shift 2;;
        --retry-failed) RETRY_FAILED=true; shift;;
```

- [ ] **Step 2: Implement `--restart-from` logic**

Before the pass 1 section, add logic to clear manifest from the specified step onward:

```bash
if [ -n "$RESTART_FROM" ] && [ -f "$MANIFEST" ]; then
    echo "Restarting from step: $RESTART_FROM"
    $VENV -c "
import sys; sys.path.insert(0, '$SCRIPT_DIR')
from pipeline_state import PipelineManifest
m = PipelineManifest('$MANIFEST')
p = m.data['passes'][-1]
steps = p.get('steps_complete', [])
if '$RESTART_FROM' in steps:
    idx = steps.index('$RESTART_FROM')
    p['steps_complete'] = steps[:idx]
    p['status'] = 'in_progress'
    p['current_step'] = None
    m.save()
    print(f'Cleared steps from $RESTART_FROM onward. Keeping: {steps[:idx]}')
else:
    print(f'Step $RESTART_FROM not found in completed steps: {steps}')
    sys.exit(1)
"
fi
```

- [ ] **Step 3: Implement `--retry-failed` logic**

After `--restart-from` handling, add:

```bash
if [ "$RETRY_FAILED" = true ] && [ -f "$MANIFEST" ]; then
    echo "Retrying failed items from previous run..."
    $VENV -c "
import sys, json; sys.path.insert(0, '$SCRIPT_DIR')
from pipeline_state import PipelineManifest
m = PipelineManifest('$MANIFEST')
errors = m.get_error_items()
skipped = m.get_skipped_items()
print(f'Failed items to retry: {len(errors)} errors, {len(skipped)} skipped')
for item in errors + skipped:
    print(f'  {item[\"step\"]}: {item[\"item_id\"]}')
"
    # The retry-failed flag is passed through to enrichment/extraction scripts
    # which read the manifest's error/skip lists
fi
```

- [ ] **Step 4: Fix PIPESTATUS for tee piping**

Replace the `tee` usage in the `enrich_entity` step:

```bash
# Before (exit code masked):
$VENV "$SCRIPT_DIR/enrich_entity.py" ... 2>&1 | tee /tmp/enrich_entity_output.txt

# After (exit code preserved):
$VENV "$SCRIPT_DIR/enrich_entity.py" ... 2>&1 | tee /tmp/enrich_entity_output.txt; test ${PIPESTATUS[0]} -eq 0
```

Apply this fix to all `tee` usages in the script.

- [ ] **Step 5: Pass `--events-dir` to Python scripts**

Add `--events-dir "$OUTDIR"` to each Python script invocation so events are emitted to the output directory:

```bash
$VENV "$SCRIPT_DIR/enrich_cognitive.py" "$OUTDIR/passages.json" "$OUTDIR/structure.json" -o "$OUTDIR/enriched.json" --pass-num 1 --events-dir "$OUTDIR"
```

- [ ] **Step 6: Add pipeline_start and pipeline_complete events in the shell script**

At the start of the pipeline, emit a pipeline_start event. At the end, emit pipeline_complete:

```bash
# After mkdir -p "$OUTDIR":
$VENV -c "
import sys; sys.path.insert(0, '$SCRIPT_DIR')
from pipeline_events import PipelineEventEmitter
e = PipelineEventEmitter('$OUTDIR')
e.pipeline_start('$SOURCE', '$OUTDIR', '$MODE', $MAX_PASSES)
e.close()
"

# At the very end, before the summary:
$VENV -c "
import sys, json, time; sys.path.insert(0, '$SCRIPT_DIR')
from pipeline_events import PipelineEventEmitter
e = PipelineEventEmitter('$OUTDIR')
m = json.load(open('$MANIFEST'))
total_passes = len(m['passes'])
e.pipeline_complete(total_duration_ms=0, summary={'total_passes': total_passes, 'converged': m['converged']})
e.close()
"
```

- [ ] **Step 7: Commit**

```bash
git -C /Users/mdproctor/claude/casehub/casehub-mosaic add examples/cognitive-workbench/scripts/run_pipeline.sh
git -C /Users/mdproctor/claude/casehub/casehub-mosaic commit -m "feat: add --restart-from, --retry-failed, PIPESTATUS fix Refs casehubio/neocortex#1314"
```

### Task 7: Safe-coding sweep across remaining scripts

**Files:**
- Modify: `llm_gap_sweep.py`
- Modify: `enrich_entity.py`
- Modify: `assemble_corpus.py`

**Interfaces:**
- Consumes: `safe_list`, `safe_dict` from `pipeline_safety`

- [ ] **Step 1: Add import to each script**

At the top of each file:

```python
from pipeline_safety import safe_list, safe_dict
```

- [ ] **Step 2: Replace vulnerable `.get()` patterns in `llm_gap_sweep.py`**

```python
# Line 68: result.get('new_entities', []) → safe_list(result, 'new_entities')
# Line 90: baseline.get('entities', {}) → safe_dict(baseline, 'entities')
# Line 91: ent.get('passages', []) → safe_list(ent, 'passages')
```

- [ ] **Step 3: Replace vulnerable `.get()` patterns in `enrich_entity.py`**

Scan for all `.get(key, [])` and `.get(key, {})` patterns and replace with `safe_list`/`safe_dict`. Focus on LLM-returned data paths — internal data structure access (like `passages_by_id`) can keep the original form.

- [ ] **Step 4: Replace vulnerable `.get()` patterns in `assemble_corpus.py`**

Same pattern. Focus on fields that originate from LLM output (enrichment data, structure data) rather than pipeline-internal fields.

- [ ] **Step 5: Run existing test suite to verify no regressions**

Run: `cd /Users/mdproctor/claude/casehub/casehub-mosaic/examples/cognitive-workbench/scripts && .venv/bin/python3 -m pytest -v`
Expected: all existing tests PASS

- [ ] **Step 6: Commit**

```bash
git -C /Users/mdproctor/claude/casehub/casehub-mosaic add examples/cognitive-workbench/scripts/llm_gap_sweep.py examples/cognitive-workbench/scripts/enrich_entity.py examples/cognitive-workbench/scripts/assemble_corpus.py
git -C /Users/mdproctor/claude/casehub/casehub-mosaic commit -m "feat: safe_list/safe_dict sweep across remaining pipeline scripts Refs casehubio/neocortex#1314"
```

## References

- [docs/specs/pipeline-quality-overhaul/2026-12-07-pipeline-observability-and-recovery.md] — design spec
- [casehub-mosaic/examples/cognitive-workbench/scripts/pipeline_state.py] — existing manifest tracking
- [casehub-mosaic/examples/cognitive-workbench/scripts/enrich_cognitive.py] — primary enrichment script
- [casehub-mosaic/examples/cognitive-workbench/scripts/extract_structure.py] — structural extraction script
- [casehub-mosaic/examples/cognitive-workbench/scripts/run_pipeline.sh] — pipeline orchestrator shell script
- [casehub-mosaic/examples/cognitive-workbench/scripts/llm_client.py] — shared LLM client factory
- [GitHub #1314] — focal issue
- [GitHub #1294] — parent session where crashes were observed
