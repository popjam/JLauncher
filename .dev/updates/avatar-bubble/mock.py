import sys
p=sys.argv[1]; s=open(p,encoding='utf8',newline='').read()
if "'/_bubble'" in s: sys.exit('already there')
def sub(a,b):
    global s
    assert s.count(a)==1,(a,s.count(a)); s=s.replace(a,b)
sub("def avatar_moods():\n","BUBBLE = {'lines': [], 'at': 0, 'delay': 1, 'status': 200, 'asked': []}\n\n\ndef avatar_moods():\n")
sub("                if method == 'POST' and parts[1:] == ['signals'] and AVATARS['on']:\n","""                if method == 'POST' and parts[1:] == ['line'] and AVATARS['on']:
                    BUBBLE['asked'].append(dict(data))
                    log('line', json.dumps(data))
                    time.sleep(BUBBLE['delay'])
                    if BUBBLE['status'] != 200 or not BUBBLE['lines']:
                        return self.err(BUBBLE['status'] if BUBBLE['status'] != 200 else 502, 'No line could be written now.')
                    line = dict(BUBBLE['lines'][BUBBLE['at'] % len(BUBBLE['lines'])])
                    BUBBLE['at'] += 1
                    return self.send(200, {'line': dict({'id': 'line-%d' % BUBBLE['at'], 'avatar': data.get('name'), 'kind': 'weird'}, **line)})
                if method == 'POST' and parts[1:] == ['signals'] and AVATARS['on']:
""")
sub("        if p == '/_cards' and method == 'POST':\n","""        if p == '/_bubble' and method == 'POST':
            d = self.body()
            for key in ('lines', 'delay', 'status'):
                if key in d:
                    BUBBLE[key] = d[key]
            if 'lines' in d:
                BUBBLE['at'] = 0
            if d.get('settings'):
                with open(d['settings']) as fh:
                    new = json.load(fh)
                ids = {x['id'] for x in new['settings']}
                S.big_settings['settings'] = [x for x in S.big_settings['settings'] if x['id'] not in ids] + new['settings']
                S.big_settings['groups'] = [g for g in S.big_settings['groups'] if g['id'] != 'avatar'] + new['groups']
            return self.send(200, {'lines': len(BUBBLE['lines']), 'delay': BUBBLE['delay'], 'status': BUBBLE['status'], 'asked': BUBBLE['asked']})
        if p == '/_cards' and method == 'POST':
""")
sub("GET /_push?kind=assistant[&quiet=1]","Speech bubble: POST /_bubble {\"settings\": path of app/src/test/resources/t3/avatar-settings.json, \"lines\": [{text, kind?, answer?, source?, choices?, until?}] answered in turn by /assistant/line, \"delay\": seconds, \"status\": 502 for none}; it returns what was asked. GET /_push?kind=assistant[&quiet=1]")
open(p,'w',encoding='utf8',newline='').write(s)
