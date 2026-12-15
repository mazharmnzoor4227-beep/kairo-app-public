d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
s=open(d+'Voice.kt').read()
i=s.index('/** Static Yachiyo'); j=s.index('/** Reply text safe to speak')
s=s[:i]+open('/workspace/lumi/fx/voicecall.kt.txt').read()+s[j:]
s=s.replace('import com.mazharansari.lumi.yachiyo.AvatarView\n','')
open(d+'Voice.kt','w').write(s); print('ok')
