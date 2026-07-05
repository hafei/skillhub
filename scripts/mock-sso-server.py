#!/usr/bin/env python3
import base64
import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse, urlunparse, urlencode

class MockSsoHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        parsed_url = urlparse(self.path)
        path = parsed_url.path
        query = parse_qs(parsed_url.query)

        if path == '/sso/login':
            # Check Basic Auth
            auth_header = self.headers.get('Authorization')
            if not auth_header or not auth_header.startswith('Basic '):
                self.send_response(401)
                self.send_header('WWW-Authenticate', 'Basic realm="Mock SSO System"')
                self.send_header('Content-Type', 'text/plain; charset=utf-8')
                self.end_headers()
                self.wfile.write(b"Unauthorized: Basic Auth Required")
                return

            try:
                # Decode base64 credentials
                encoded_creds = auth_header.split(' ', 1)[1]
                decoded_creds = base64.b64decode(encoded_creds).decode('utf-8')
                username = decoded_creds.split(':', 1)[0]
            except Exception:
                self.send_response(400)
                self.send_header('Content-Type', 'text/plain; charset=utf-8')
                self.end_headers()
                self.wfile.write(b"Bad Request: Invalid Credentials")
                return

            # Get redirecturl
            redirect_urls = query.get('redirecturl')
            if not redirect_urls:
                self.send_response(400)
                self.send_header('Content-Type', 'text/plain; charset=utf-8')
                self.end_headers()
                self.wfile.write(b"Missing redirecturl parameter")
                return

            redirect_url = redirect_urls[0]
            ticket = f"mock_jwt_ticket_{username}"

            # Append jwt_ticket to redirect_url
            parsed_redir = urlparse(redirect_url)
            redir_query = parse_qs(parsed_redir.query)
            redir_query['jwt_ticket'] = [ticket]
            
            # Construct new query string
            new_query = urlencode(redir_query, doseq=True)
            new_redir = urlunparse((
                parsed_redir.scheme,
                parsed_redir.netloc,
                parsed_redir.path,
                parsed_redir.params,
                new_query,
                parsed_redir.fragment
            ))

            self.send_response(302)
            self.send_header('Location', new_redir)
            self.end_headers()
            return

        elif path == '/sso/valid':
            tickets = query.get('jwt_ticket')
            if not tickets or not tickets[0].startswith('mock_jwt_ticket_'):
                response_data = {"isvalid": "false", "user": ""}
            else:
                username = tickets[0][len('mock_jwt_ticket_'):]
                response_data = {"isvalid": "true", "user": f"DEV\\{username}"}

            self.send_response(200)
            self.send_header('Content-Type', 'application/json')
            self.end_headers()
            self.wfile.write(json.dumps(response_data).encode('utf-8'))
            return

        else:
            self.send_response(404)
            self.send_header('Content-Type', 'text/plain')
            self.end_headers()
            self.wfile.write(b"Not Found")

def run(port=9000):
    server_address = ('', port)
    httpd = HTTPServer(server_address, MockSsoHandler)
    print(f"Mock SSO Server running on port {port}...")
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        pass
    print("\nStopping Mock SSO Server.")

if __name__ == '__main__':
    port = 9000
    if len(sys.argv) > 1:
        try:
            port = int(sys.argv[1])
        except ValueError:
            pass
    run(port)
