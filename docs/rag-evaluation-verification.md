# RAG Evaluation Verification Notes

## Commands

### Backend

Command:

```bash
mvn "-Dmaven.repo.local=D:\Learn\project\AiTicketSystem\.m2\repository" -f "D:\Learn\project\AiTicketSystem\backend\pom.xml" test
```

Result: passed, 44 tests.

Backend tests added:

- `RagEvalValidationServiceTest`
- `RagTraceCollectorTest`
- `MainAiServiceImplArchitectureTest`

### Python Worker

Command:

```bash
python -m pytest rag_eval_worker/tests
```

Result: passed, 14 tests.

### Frontend Build

Command:

```bash
cmd /c "cd /d D:\Learn\project\AiTicketSystem\frontend && npm run build"
```

Result: passed.

### Frontend Lint

Command:

```bash
npm run lint
```

Result: failed on existing repository lint issues outside the new RAG evaluation page, including unused variables and pre-existing global Element Plus references. The new RAG evaluation route and page passed the production build.
