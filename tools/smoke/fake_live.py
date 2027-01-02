"""A stand-in for Gemini Live: accepts the setup, counts what it receives, answers nothing."""
import asyncio
import json
import sys

import websockets


async def session(socket):
    audio = video = 0
    try:
        async for message in socket:
            data = json.loads(message)
            if "setup" in data:
                config = data["setup"]["generationConfig"]
                print("SETUP", data["setup"]["model"], config.get("speechConfig"),
                      data["setup"].get("proactivity"), flush=True)
                await socket.send(json.dumps({"setupComplete": {}}))
            media = data.get("realtimeInput", {})
            audio += "audio" in media
            video += "video" in media
    except websockets.ConnectionClosed:
        pass
    print("CLOSED audio=%d video=%d" % (audio, video), flush=True)


async def main():
    async with websockets.serve(session, "0.0.0.0", int(sys.argv[1]), max_size=None):
        await asyncio.Future()


asyncio.run(main())
