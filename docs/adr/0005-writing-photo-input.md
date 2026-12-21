# ADR 0005. A photo of the letter and confirming the recognised text

**Status: accepted for the MVP.**

People can prepare for the written exam in the usual way, on paper, and still get digital feedback.

- Schreiben in the mock and separate letters support typing, the camera and the gallery. The learner sees the chosen photo and starts recognition explicitly, and the app asks for consent before the first upload. Kotlin accepts one JPEG image in `writing_ocr` and passes it to OpenAI.
- The model transcribes the original text with its mistakes and marks unreadable places. The learner compares the result, confirms inserting it or replacing the draft, and can edit the text before submitting it. Feedback is started separately after submission.
- The application database stores only the accepted text of the letter. The original photo is not part of attempt records or analytics. The transcription stays in server memory for an hour, so the same photo is not paid for twice. Recognition is accounted for separately from feedback. The image goes to the model API with `store: false`.

The builds and a scenario with a test answer from the provider have been checked. The quality of recognition on real pages remains to be checked in the pilot.
