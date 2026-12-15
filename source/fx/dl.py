p='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/Linux24.kt'
s=open(p).read()
old='''                val head = (URL(u).openConnection() as HttpURLConnection).apply { requestMethod = "HEAD"; connectTimeout = 15000; readTimeout = 20000 }
                val total = head.contentLengthLong; val ranges = head.getHeaderField("Accept-Ranges")?.contains("bytes") == true; head.disconnect()'''
new='''                // Probe with a 1-byte Range GET: works on servers that reject HEAD, and a 206 answer proves Range support.
                val head = get(u).apply { setRequestProperty("Range", "bytes=0-0") }
                val hc = head.responseCode
                if (hc !in 200..299) { head.disconnect(); error("HTTP " + hc) }
                val ranges = hc == 206
                val total = if (ranges) head.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1L else head.contentLengthLong
                head.disconnect()'''
assert old in s; s=s.replace(old,new)
old2='''                        if (code == 200 && have > 0) { have = 0; seg.delete(); done.set(0) }   // server ignored Range'''
new2='''                        if (parts > 1 && code != 206) error("Server did not return the requested byte range")   // a 200 would write the whole file into this part
                        if (code == 200 && have > 0) { have = 0; seg.delete(); done.set(0) }   // server ignored Range: start over'''
assert old2 in s; s=s.replace(old2,new2)
open(p,'w').write(s); print('ok')
