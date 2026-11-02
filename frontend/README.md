# Brand Message Project Review UI

Standalone React/Vite frontend prototype for the A/B/C/G MVP flow:
Google sign-in entry, projects, source documents and baseline selection, raw change request intake, Agent 1 item review, and Agent 2 evidence/scope review.

```bash
npm install
npm run dev
```

The current workflow uses in-memory sample data. Google OAuth, document upload, Agent 1/2 job execution, and persisted project/request data are not connected yet. The Google login endpoint exists in the backend, but the browser OAuth client configuration is not available in this frontend workspace.