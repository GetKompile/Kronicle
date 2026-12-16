# Skill: /kronicle-voice

Record or transcribe a voice memo or meeting audio file with Whisper:
1. Use Kompile's `dictation` tool (or `kompile-loader-audio` Whisper transcription) if an audio file or microphone recording needs transcription.
2. Persist the timestamped transcript with `transcribe_audio_entry`.
3. Call `find_related_entries` and `list_open_threads` to connect people, topics, and follow-ups from the recording.
