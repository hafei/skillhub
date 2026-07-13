#!/usr/bin/env python3
import urllib.request
import json
import time

PORT = 9876
URL = f"http://localhost:{PORT}"

print("[*] Sending test Webhook request to receiver...")

# 1. 构造测试 payload（模拟 SkillHub 的 Envelope 结构）
payload = {
    "id": "evt_01j2m4x5t6y7z8a9b0c1d2e3f4",
    "event": "skill.published",
    "timestamp": "2026-07-13T11:00:00Z",
    "delivery_id": "dlv_1234567890abcdef",
    "source": {
        "platform": "skillhub",
        "version": "1.0"
    },
    "actor": {
        "id": "admin-1",
        "type": "user"
    },
    "data": {
        "skillName": "antigravity-ai",
        "version": "v1.0.0",
        "namespace": "@global"
    }
}

body_bytes = json.dumps(payload).encode('utf-8')
timestamp = str(int(time.time()))

# 2. 发送 HTTP POST 请求
req = urllib.request.Request(
    URL,
    data=body_bytes,
    headers={
        "Content-Type": "application/json",
        "X-SkillHub-Timestamp": timestamp,
        "X-SkillHub-Delivery": "dlv_1234567890abcdef",
        "X-SkillHub-Event": "skill.published",
        "User-Agent": "SkillHub-Webhook/1.0"
    },
    method="POST"
)

try:
    with urllib.request.urlopen(req) as response:
        res_body = response.read().decode('utf-8')
        print(f"[+] Response Code: {response.status}")
        print(f"[+] Response Body: {res_body}")
except Exception as e:
    print(f"[!] Request failed: {e}")
