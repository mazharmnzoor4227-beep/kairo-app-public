import re
s=open('/workspace/lumi/app/src/main/assets/bg/intro/frost-background.html').read()
for pat in ['function Ud(','Ud=function','Ud=(',',Ud=',';Ud=','Ud=']:
    print(pat, [m.start() for m in re.finditer(re.escape(pat),s)][:5])
i=s.find('Ud=')
print(s[i:i+900])
k=s.find('__=')
print('css at',k)
st=s.find('.stage{',k); print(s[st-200:st+500])
