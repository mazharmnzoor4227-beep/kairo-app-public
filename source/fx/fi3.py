import re,sys
s=open('/workspace/lumi/app/src/main/assets/bg/intro/frost-background.html').read()
for pat in sys.argv[1:]:
    ms=list(re.finditer(re.escape(pat),s))
    print('=====',repr(pat), len(ms))
    for m in ms[:3]:
        print(m.start(), repr(s[max(0,m.start()-int(sys.argv[0] and 0)-250):m.start()+450])); print()
