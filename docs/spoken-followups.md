# Spoken follow-up benchmark

On November 29, 2026, direct Realtime answers reduced the median wait for playable audio by 6.12 seconds. The estimated API cost increased by about $0.41 per 1,000 spoken answers in this sample.

| Voice path | Answers returned | Model calls per answer | Median time to ready audio | Mean generated audio | Estimated mean USD per answer |
| --- | ---: | ---: | ---: | ---: | ---: |
| Realtime hears the question, Luna answers, Realtime narrates | 6/6 | 3 | 11.55 s | 6.46 s | $0.002995 |
| Realtime hears and answers the question | 6/6 | 1 | 5.44 s | 6.36 s | $0.003409 |

## Paired trials

Windows speech synthesis produced three English recordings. Each recording ran twice through each path with the same goal, highlighted Screen timeout control, Display heading and confirmed progress. The order alternated within each pair. No retries were needed in these twelve attempts.

| Recorded question | Trial | Previous seconds | Direct seconds | Previous USD | Direct USD |
| --- | ---: | ---: | ---: | ---: | ---: |
| What does screen timeout mean? | 1 | 12.06 | 5.42 | $0.003722 | $0.003143 |
| Does opening this menu change the setting immediately? | 1 | 11.22 | 5.39 | $0.002771 | $0.003590 |
| Why am I on the Display screen? | 1 | 11.49 | 5.58 | $0.002637 | $0.004417 |
| What does screen timeout mean? | 2 | 11.72 | 5.64 | $0.003074 | $0.003101 |
| Does opening this menu change the setting immediately? | 2 | 10.87 | 5.44 | $0.002954 | $0.002807 |
| Why am I on the Display screen? | 2 | 11.62 | 5.44 | $0.002815 | $0.003393 |

The timer started with a complete microphone recording in server memory and stopped when the complete answer audio was ready to play. It included the OpenAI connections, model processing and audio buffering. Recording, client HTTP transfers, Android screen revalidation and speaker startup were outside the timer. This trial covered one step and one synthetic voice. Real users, different answer lengths and network conditions can change the result.

Costs use the token usage returned by each API call and standard USD rates, including cached inputs where reported. The previous path used GPT-6 Luna for the explanation. Both paths used GPT-Realtime-2.1 mini for audio. Planning and screen-step requests are common to both and were outside the comparison. [Realtime rates](https://developers.openai.com/api/docs/models/gpt-realtime-2.1-mini) and [Luna rates](https://developers.openai.com/api/docs/models/gpt-6-luna).
