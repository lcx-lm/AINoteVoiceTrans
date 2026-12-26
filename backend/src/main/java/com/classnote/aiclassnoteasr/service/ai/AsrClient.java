package com.classnote.aiclassnoteasr.service.ai;

import java.nio.file.Path;

public interface AsrClient {

    AsrResult transcribe(Path audioPath, String language, long durationMs);
}
