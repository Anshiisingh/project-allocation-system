FROM python:3.13-slim AS build
RUN pip install --no-cache-dir uv
WORKDIR /app
ENV UV_LINK_MODE=copy UV_COMPILE_BYTECODE=1
# "--extra abstractive" adds PyTorch and Transformers, which the model-written summaries need.
ARG EXTRAS=""
COPY pyproject.toml uv.lock ./
RUN uv sync --frozen --no-dev --no-install-project ${EXTRAS}
COPY src src
RUN uv sync --frozen --no-dev --no-editable ${EXTRAS}

FROM python:3.13-slim
RUN useradd --system --uid 10001 --create-home app && mkdir /models && chown app /models
COPY --from=build /app/.venv /app/.venv
ENV PATH="/app/.venv/bin:$PATH" NLP_MODEL_DIR=/models HF_HOME=/models/huggingface
USER app
VOLUME /models
EXPOSE 8001
HEALTHCHECK --interval=5s --timeout=3s --start-period=180s \
  CMD ["python", "-c", "import urllib.request as u; u.urlopen('http://127.0.0.1:8001/health')"]
CMD ["uvicorn", "nlp_service.main:app", "--host", "0.0.0.0", "--port", "8001"]
