#!/usr/bin/env python3
import json
import time
import sys
from http.server import HTTPServer, BaseHTTPRequestHandler

class WebhookReceiverHandler(BaseHTTPRequestHandler):
    def do_POST(self):
        content_length = int(self.headers.get('Content-Length', 0))
        post_data = self.rfile.read(content_length)

        # 1. 提取头部
        timestamp_header = self.headers.get('X-SkillHub-Timestamp')
        delivery_id = self.headers.get('X-SkillHub-Delivery')
        event_type = self.headers.get('X-SkillHub-Event')

        print(f"\n[+] Received Webhook Request:")
        print(f"    Event Type  : {event_type}")
        print(f"    Delivery ID : {delivery_id}")
        print(f"    Timestamp   : {timestamp_header}")

        # 2. 校验时间戳 (防重放攻击，允许 5 分钟差值)
        if not timestamp_header:
            self.send_response(400)
            self.end_headers()
            self.wfile.write(b"Missing X-SkillHub-Timestamp header")
            print("    [!] Rejected: Missing Timestamp")
            return

        try:
            event_time = int(timestamp_header)
            current_time = int(time.time())
            if abs(current_time - event_time) > 300:
                self.send_response(400)
                self.end_headers()
                self.wfile.write(b"Rejected: Clock drift too large")
                print(f"    [!] Rejected: Clock drift too large (Diff: {abs(current_time - event_time)}s)")
                return
        except ValueError:
            self.send_response(400)
            self.end_headers()
            self.wfile.write(b"Invalid X-SkillHub-Timestamp header")
            print("    [!] Rejected: Invalid Timestamp format")
            return

        # 3. 解析并显示信封 payload
        try:
            payload_json = json.loads(post_data.decode('utf-8'))
            print("    [+] Payload (Envelope):")
            print(json.dumps(payload_json, indent=4, ensure_ascii=False))
        except Exception as e:
            print(f"    [!] Failed to parse payload JSON: {e}")
            print(f"        Raw body: {post_data}")

        # 4. 响应成功
        self.send_response(200)
        self.send_header('Content-Type', 'application/json')
        self.end_headers()
        self.wfile.write(json.dumps({"status": "success", "message": "Event processed successfully"}).encode('utf-8'))
        print("    [+] Successfully processed and accepted!")

def run(port=9000):
    server_address = ('', port)
    httpd = HTTPServer(server_address, WebhookReceiverHandler)
    print(f"[*] Webhook Receiver Client running on port {port}...")
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        print("\n[*] Shutting down server...")
        httpd.server_close()

if __name__ == '__main__':
    port = 9000
    if len(sys.argv) > 1:
        try:
            port = int(sys.argv[1])
        except ValueError:
            print(f"Usage: {sys.argv[0]} [port]")
            sys.exit(1)
    run(port)
