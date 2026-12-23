from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="NLP_")

    model_dir: Path = Path.home() / ".cache" / "project-allocation" / "models"
    summary_model: str = "sshleifer/distilbart-cnn-6-6"
    # Pinning a commit keeps the downloaded weights from changing under us.
    summary_revision: str = "main"
