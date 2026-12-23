from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="NLP_")

    model_dir: Path = Path.home() / ".cache" / "project-allocation" / "models"
    summary_model: str = "sshleifer/distilbart-cnn-6-6"
    # The safetensors copy made by Hugging Face's own converter bot. The main revision only has the
    # old pickle format, which can run code when loaded and which PyTorch now refuses. The 260
    # tensors were compared with the main revision's Flax weights and are the same.
    summary_revision: str = "6c3b7d1f25fa7e46a801ad41790679138628dca5"
