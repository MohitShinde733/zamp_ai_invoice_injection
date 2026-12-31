# Deploy to Hugging Face Spaces (Docker, free)

This is a **single-container demo** setup for Hugging Face Spaces. It runs Postgres (pgvector), the OCR service, and the Spring Boot backend in one container.

> Limitations: free Spaces are ephemeral (uploads/DB reset on restart/rebuild), cold starts are slow (Java + OCR models), and this is not a production setup.

## What was added

- `Dockerfile` (repo root) — HF Spaces Docker build
- `start-hf.sh` — starts Postgres + OCR + backend inside the container
- `.dockerignore` — keeps the build context small

The existing `docker-compose.yml` / local Docker setup is unchanged.

## 1) Create a Space

1. Go to https://huggingface.co/new-space
2. **Space SDK:** `Docker`
3. **Hardware:** `CPU basic` (free, 2 vCPU / 16 GB RAM) — no card required
4. Create the Space

## 2) Push this repo to the Space

> If your Space already has a README created by Hugging Face, keep its YAML metadata block (the `---` block with `sdk: docker`, `app_port: 7860`, etc.). You can copy this into the top of `README.md` before pushing:
>
> ```yaml
> ---
> title: Zamp Invoice
> emoji: 📄
> colorFrom: blue
> colorTo: green
> sdk: docker
> app_port: 7860
> ---
> ```

From this project:

```sh
cd /Users/lekhanashinde/Documents/Zamp_Ai_Project

# add HF space as a remote (replace <your-user> and <your-space>)
git remote add space https://huggingface.co/spaces/<your-user>/<your-space>

# push (use the branch HF expects, usually main)
git push space main
```

If your local branch is not `main`:

```sh
git push space HEAD:main
```

You’ll be prompted for your Hugging Face username and an access token (create one at https://huggingface.co/settings/tokens with write access).

## 3) Set Space secrets (env vars)

In the Space: **Settings → Variables and secrets** add:

- `OPENROUTER_API_KEY` = your OpenRouter key (required for AI extraction)
- `JWT_SECRET` = a long random secret (recommended)

Optional (defaults already work inside the container):

- `OPENROUTER_CHAT_MODEL` (default: `openai/gpt-4o-mini`)
- `OPENROUTER_BASE_URL` (default: `https://openrouter.ai/api`)
- `OCR_ENGINE` (default: `paddle`)

## 4) Wait for build

The first build takes a while (Maven deps + OCR models). Watch the **Logs** tab.

When ready, the app is served by the Space on port `7860` (the backend listens on `7860`).

## Local smoke test of the HF image (optional)

```sh
docker build -t zamp-hf .
docker run --rm -p 7860:7860 -e OPENROUTER_API_KEY=your_key zamp-hf
# open http://localhost:7860
```

## Notes

- **Ephemeral:** the DB and uploaded files live inside the container (`/home/user/data`) and are lost on restart/rebuild (free tier).
- **Memory:** `JAVA_TOOL_OPTIONS` defaults to `-Xmx768m -Xms256m` in `start-hf.sh`.
- **Health:** the app exposes `/actuator/health`.
