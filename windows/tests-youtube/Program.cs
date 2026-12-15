using Spotless.Windows.YouTube;

int count=0;
void Check(bool value)
{
    if(!value)throw new Exception($"YouTube invariant {count+1} failed");
    count++;
}
const string sample="M7lc1UVf-VE"; // YouTube IFrame Player API example
foreach (string address in new[] {
    "https://youtu.be/"+sample+"?si=do-not-forward",
    "https://www.youtube.com/watch?v="+sample+"#t=100",
    "https://m.youtube.com/watch?list=ignored&v="+sample+"&t=20",
    "https://music.youtube.com/watch?v="+sample+"&pp=ignored",
    "https://WWW.YOUTUBE.com/shorts/"+sample,
    "https://youtube.com/live/"+sample, "https://youtube.com/embed/"+sample,
    "https://www.youtube-nocookie.com/embed/"+sample, " https://youtu.be/"+sample+" "
}) {
    var link=YouTubeLink.Parse(address);
    Check(link?.Id==sample);
    Check(link!.Watch.AbsoluteUri=="https://www.youtube.com/watch?v="+sample);
    Check(link.Page=="https://spotless.windows/player.html#"+sample);
}
foreach (string? address in new string?[] {
    null,"",sample,"spotify:track:1234","javascript:alert(1)","file:///c:/"+sample,
    "https://youtube.com.evil.test/watch?v="+sample,"https://www.youtube.com@evil.test/watch?v="+sample,
    "https://evil.test@youtube.com/watch?v="+sample,"https://@youtube.com/watch?v="+sample,
    "https://youtu.be:8010/"+sample,"https://youtu.be/%2F"+sample,"https://youtu.be/"+sample+"/1",
    "https://youtu.be/../"+sample,"https://youtu.be/bad/../"+sample,"https://youtu.be//"+sample,
    "https://www.youtube.com/watch?v="+sample+"&v=aaaaaaaaaaa","https://youtube.com/watch?vi="+sample,
    "http://youtube.com/watch?v="+sample,"https://youtube.com/play/v/"+sample,
    "https://youtu.be/"+sample+"\n?foo","https://youtube.com/watch?list=example",
    "https://www.youtubе.com/watch?v="+sample, "https://www.youtube-nocookie.com/watch?v="+sample,
    "https://youtu.be/bcdé1234567","https://youtu.be/1234_6789<0","https://youtu.be/"+sample+"?sub="+new string('a',4096)
})Check(YouTubeLink.Parse(address)==null);
foreach(char c in Enumerable.Range(0,256).Select(code=>(char)code))
{
    string test="https://youtu.be/A-3B9"+c+"P123_";
    Check((YouTubeLink.Parse(test)!=null)==(char.IsAsciiLetterOrDigit(c)||c is '_' or '-'));
}
Check(YouTubeLink.ExternalTarget(false,"https://www.youtube.com/")==null);
Check(YouTubeLink.ExternalTarget(true,"https://www.youtube.com/")?.Host=="www.youtube.com");
foreach(var link in new[]{"spotify:album:anything", "file:///a", "javascript:alert(1)", "http://foo",
                             "https://127.0.0.1/test", "https://localhost:444/a","https://u:p@example.org/"})
    Check(YouTubeLink.ExternalTarget(true,link)==null);
foreach(string code in new[]{"ready","playing","paused","ended","buffering","error","timeout","hidden","small",
                                 "error:2","error:5","error:100","error:101","error:150","error:153"})
    Check(!string.IsNullOrWhiteSpace(YouTubeLink.Status(code)));
Check(YouTubeLink.Status("playing-with-secrets")==null);
Console.WriteLine($"{count} YouTube URL, status and handoff checks passed.");
