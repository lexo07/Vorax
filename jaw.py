"""Measure mono OGG voice levels at 20 Hz for the client rig. Does not write audio."""
from pathlib import Path
import numpy as np
import soundfile as sf

main = Path(__file__).resolve().parent / 'src' / 'main'
sources = main / 'resources' / 'assets' / 'vorax' / 'sounds'
rows = []
for path in sorted(sources.glob('*.ogg')):
    if path.stem in ('bite0','blow0','rattle0','scrape0'):
        continue
    pcm, rate = sf.read(path)
    step = rate // 20
    rms = np.array([np.mean(pcm[k:k+step]**2)**.5 for k in range(0,len(pcm),step)])
    peak = max(1e-5,np.percentile(rms,94))
    db = 20*np.log10(np.maximum(1e-5, rms/peak))
    v = np.clip((db+34)/34,0,1)**1.65
    # A short attack and slower release approximate the inertia of the hinge.
    x = np.pad(v,(2,1))
    y = .12*x[:-3] + .26*x[1:-2] + .48*x[2:-1] + .14*x[3:]
    data=''.join(format(round(i*15),'x') for i in y)+'0'
    rows.append('            case "' + path.stem + '" -> "' + data + '";')
out=main / 'java' / 'io' / 'github' / 'lexlavelock' / 'vorax' / 'VoiceLevels.java'
out.write_text("""package io.github.lexlavelock.vorax;

// Measured by jaw.py from the shipped recordings. One hex digit per game tick.
final class VoiceLevels {
    static String forClip(String path){
        return switch(path){
""" + '\n'.join(rows) + """
            default -> "";
        };
    }
    static float at(String data,float age){
        if(age<0 || age>=data.length()-1)return 0;
        int tick=(int)age;
        float a=Character.digit(data.charAt(tick),16),b=Character.digit(data.charAt(tick+1),16);
        return (a+(b-a)*(age-tick))/15;
    }
}
""",encoding="utf8",newline="\n")
