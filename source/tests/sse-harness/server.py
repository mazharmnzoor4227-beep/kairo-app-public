import http.server, time, json
class H(http.server.BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def do_POST(self):
        n = int(self.headers.get('Content-Length', 0)); req = json.loads(self.rfile.read(n))
        assert self.headers.get('Accept-Encoding') == 'identity'
        self.send_response(200); self.send_header('Content-Type', 'text/event-stream'); self.send_header('Transfer-Encoding', 'chunked'); self.end_headers()
        def send(o):
            b = ('data: ' + json.dumps(o) + '\n\n').encode(); self.wfile.write(b'%x\r\n' % len(b) + b + b'\r\n'); self.wfile.flush()
        roles = [m['role'] for m in req['messages']]
        if 'tool' not in roles:
            for w in ['The user wants ', 'a web search. ', 'I will write my own query.']: send({'choices':[{'delta':{'reasoning_content': w}}]}); time.sleep(0.15)
            send({'choices':[{'delta':{'tool_calls':[{'index':0,'id':'call_1','type':'function','function':{'name':'web_search','arguments':''}}]}}]})
            for part in ['{"query": "re', 'searcher ro', 'le web research tips"}']: send({'choices':[{'delta':{'tool_calls':[{'index':0,'function':{'arguments':part}}]}}]}); time.sleep(0.1)
        else:
            tm = [m for m in req['messages'] if m['role']=='tool'][0]; am = [m for m in req['messages'] if m.get('tool_calls')][0]
            ok = tm['tool_call_id']=='call_1' and 'https://example.org/research' in tm['content'] and am['tool_calls'][0]['function']['name']=='web_search' and json.loads(am['tool_calls'][0]['function']['arguments'])['query']=='researcher role web research tips'
            print('ROUND2 request carries assistant tool_call + tool result with URLs:', ok, flush=True)
            for w in ['Based on ', 'the pages ', 'I read: ', 'see example.org.']: send({'choices':[{'delta':{'content': w}}]}); time.sleep(0.15)
        b = b'data: [DONE]\n\n'; self.wfile.write(b'%x\r\n' % len(b) + b + b'\r\n0\r\n\r\n'); self.wfile.flush()
    def log_message(self, *a): pass
http.server.ThreadingHTTPServer(('127.0.0.1', 8798), H).serve_forever()
