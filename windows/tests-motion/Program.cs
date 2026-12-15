using Spotless.Windows;

int checks=0;
void Check(bool value,string test)
{
    checks++;
    if(!value)throw new InvalidOperationException(test);
}

foreach(bool? setting in new bool?[] { null, false, true })
foreach(bool contrast in new[] { false, true })
foreach(bool smoke in new[] { false, true })
    Check(MotionPolicy.Allow(setting,contrast,smoke)==(setting==true&&!contrast&&!smoke),"OS preference fails closed");

var routes=new[] {"home","library","settings","playlist","album","artist","search","player","lyrics","queue","mini","spotify","welcome"};
foreach(var from in routes)
foreach(var to in routes)
foreach(var back in new[] {false,true})
{
    var motion=MotionPolicy.Navigation(from,to,back);
    if(from=="mini" || to=="mini" || to=="welcome")
    {
        Check(motion is null,"Real window resize and welcome are not route animations");
        continue;
    }
    Check(motion is { Milliseconds:<=200 and >=120, Opacity:>=.9f and <=1f },"Motion remains short and legible");
    var p=motion!.Value;
    Check(MathF.Abs(p.X)<=10&&MathF.Abs(p.Y)<=10,"Translation cannot outrun input affordances");
    if(to=="search")Check(p.X==0&&p.Y==0,"Search suggestions don't move when keyboard focus arrives");
    if(from=="welcome")Check(p.X==0&&p.Y==0,"Welcome exit is not a hard push");
    if(MotionPolicy.Surface(from)==MotionPolicy.Surface(to)&&to!="search")
        Check(back?p.X<0:p.X>0,"Back and forward arrive in opposite directions");
}

for(int layout=0;layout<=3;layout++)
{
    DockStyle main=MotionPolicy.Dock("home",layout)!.Value, stage=MotionPolicy.Dock("player",layout)!.Value;
    Check(main==MotionPolicy.Dock("playlist",layout)&&main==MotionPolicy.Dock("album",layout)&&main==MotionPolicy.Dock("search",layout),"Browse routes keep one dock");
    Check(stage==MotionPolicy.Dock("queue",layout)&&stage==MotionPolicy.Dock("lyrics",layout),"Stage routes keep one dock");
    Check(main!=stage&&main.Height+main.Bottom+13==(layout>=2?104:91)&&stage.Height+stage.Bottom+15==133,"Retained dock matches original reserved geometry");
    Check(MotionPolicy.Dock("spotify",layout) is null&&MotionPolicy.Dock("mini",layout) is null&&MotionPolicy.Dock("welcome",layout) is null,"No browse dock in account, compact, or welcome");
    if(layout!=3)Check(main!=MotionPolicy.Dock("home",layout+1)&&stage!=MotionPolicy.Dock("player",layout+1),"Responsive breakpoint renews controls");
}

foreach(int count in new[]{0,25,49,66})
{
    for(int i=0;i<=10_000;i++)
    {
        double p=i/10_000.0;
        var expected=Enumerable.Range(1,count).Count(x=>(double)x/count<=p);
        Check(expected==MotionPolicy.WaveFill(p,count),$"Waveform mismatched original render: {count} at {p}");
    }
    for(int i=0;i<=count;i++)
        Check(MotionPolicy.WaveFill(count==0?0:(double)i/count,count)==i,"Every exact bar boundary");
    Check(MotionPolicy.WaveFill(double.NaN,count)==0 && MotionPolicy.WaveFill(-.5,count)==0 && MotionPolicy.WaveFill(1.5,count)==count,"Out-of-domain progress");
}

var owner=new OneShotMotion();
int mounted=0, starts=0, stops=0, max=0;
void Start(bool fail=false)
{
    owner.Play(()=>
    {
        if(fail)return null; // unsupported compositor, no hidden/spinning view
        mounted++;starts++;max=Math.Max(max,mounted);
        return ()=>{mounted--;stops++;};
    });
}
var random=new Random(15471);
for(int i=0;i<50_000;i++)
{
    switch(random.Next(7))
    {
        case 0: owner.SetAllowed(true); break;
        case 1: owner.SetAllowed(false); break;
        case 2: owner.Stop(); break; // reflow, data refresh, close
        case 3: Start(fail:true); break;
        default: Start(); break; // quick clicks or reverse
    }
    Check(mounted is 0 or 1 && owner.HasOwner==(mounted==1),"At most one route motion retains ownership");
    if(!owner.Allowed)Check(mounted==0,"Reduced motion settled before returning");
}
owner.SetAllowed(false);owner.Stop();owner.Stop();
Check(max==1&&mounted==0&&starts==stops,"No leaked/duplicated settle on interruption or disposal");
Console.WriteLine($"{checks:N0} assertions passed. 50,000 seeded interruption/policy operations; {starts:N0} starts / {stops:N0} settled.");
