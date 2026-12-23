import asyncio
import json

import httpx
import pytest

from services.gateway.bifrost import BifrostClient, BifrostError


async def mock_client(handler, timeout=130):
    client = BifrostClient('https://model.test', timeout)
    await client.close()
    client._client = httpx.AsyncClient(transport=httpx.MockTransport(handler), base_url='https://model.test')
    return client


async def generate(client):
    return await client.create_chat_completion(model='server-model', system_prompt=None, user_message='Question')


@pytest.mark.parametrize('statuses', [(503, 200), (503, 503)])
def test_503_retried_once_with_backoff_and_identical_payload(monkeypatch, statuses):
    calls, delays = [], []

    async def backoff(delay):
        delays.append(delay)

    monkeypatch.setattr('services.gateway.bifrost.asyncio.sleep', backoff)

    def handle(request):
        status = statuses[len(calls)]
        calls.append(json.loads(request.content))
        return httpx.Response(status, json={'model': 'server-model', 'choices': [{'message': {'content': 'Answer'}}]})

    async def exercise():
        client = await mock_client(handle)
        try:
            if statuses[-1] == 200:
                assert (await generate(client)).content == 'Answer'
            else:
                with pytest.raises(BifrostError) as exc:
                    await generate(client)
                assert exc.value.status_code == 503
                assert exc.value.detail == 'Model gateway is temporarily unavailable'
        finally:
            await client.close()
        assert len(calls) == 2
        assert calls[0] == calls[1]
        assert len(delays) == 1 and 1 <= delays[0] <= 2

    asyncio.run(exercise())


@pytest.mark.parametrize(('status', 'public_status'), [(400, 502), (401, 502), (403, 502), (429, 503), (500, 503), (502, 503), (504, 504)])
def test_other_statuses_are_not_retried(status, public_status):
    calls = []

    def handle(request):
        calls.append(request)
        return httpx.Response(status, json={'error': 'private upstream detail'})

    async def exercise():
        client = await mock_client(handle)
        try:
            with pytest.raises(BifrostError) as exc:
                await generate(client)
            assert exc.value.status_code == public_status
            assert 'private' not in exc.value.detail
            assert len(calls) == 1
        finally:
            await client.close()

    asyncio.run(exercise())


def test_deadline_includes_retry_delay(monkeypatch):
    calls = []

    async def backoff(delay):
        await asyncio.Event().wait()

    monkeypatch.setattr('services.gateway.bifrost.asyncio.sleep', backoff)

    def handle(request):
        calls.append(request)
        return httpx.Response(503)

    async def exercise():
        client = await mock_client(handle, timeout=0.01)
        try:
            with pytest.raises(BifrostError) as exc:
                await generate(client)
            assert exc.value.status_code == 504
            assert len(calls) == 1
        finally:
            await client.close()

    asyncio.run(exercise())


def test_cancellation_during_backoff_does_not_send_second_attempt(monkeypatch):
    async def exercise():
        entered_backoff = asyncio.Event()
        calls = []

        async def backoff(delay):
            entered_backoff.set()
            await asyncio.Event().wait()

        monkeypatch.setattr('services.gateway.bifrost.asyncio.sleep', backoff)

        def handle(request):
            calls.append(request)
            return httpx.Response(503)

        client = await mock_client(handle)
        try:
            task = asyncio.create_task(generate(client))
            await entered_backoff.wait()
            task.cancel()
            with pytest.raises(asyncio.CancelledError):
                await task
            assert len(calls) == 1
        finally:
            await client.close()

    asyncio.run(exercise())


@pytest.mark.parametrize('failure', [httpx.ReadTimeout, httpx.ConnectError])
def test_transport_errors_are_not_retried(failure):
    calls = []

    def handle(request):
        calls.append(request)
        raise failure('private network detail', request=request)

    async def exercise():
        client = await mock_client(handle)
        try:
            with pytest.raises(BifrostError) as exc:
                await generate(client)
            assert exc.value.status_code == (504 if failure is httpx.ReadTimeout else 503)
            assert len(calls) == 1
        finally:
            await client.close()

    asyncio.run(exercise())
