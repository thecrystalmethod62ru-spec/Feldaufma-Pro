"""Original procedural 3D Tiefbau fixtures. Run with Blender in background.
No imported assets. RGB rendered by Cycles, masks by first-hit camera rays.
Experimental synthetic data only, not a substitute for field validation.
"""
import argparse
import hashlib
import json
import math
from pathlib import Path
import random
import struct
import sys
import zlib
import bpy
import _cycles
import numpy as np
from mathutils import Vector
sys.path.insert(0,str(Path(__file__).resolve().parent))
import utility_catalog as uc

SIZE=320
NUM_CLASSES=23

# Sparse family annotations describe visible tagged geometry only.
FITTING_FAMILIES={"Schieber":1,"Muffe":2,"Bogen":3,"T_Stueck":4,"Reduktion":5,
                  "Endkappe":6,"Anbohrbruecke":7,"Flanschverbindung":8}
FITTING_FAMILY_BY_KIND={
    "Schieber":"Schieber","Elektroschweissmuffe":"Muffe","MV_Schrumpfmuffe":"Muffe",
    "Giessharz-Verbindungsmuffe":"Muffe","Bogen_30":"Bogen","Bogen_45":"Bogen",
    "Bogen_90":"Bogen","T_Stueck_90":"T_Stueck","Reduktion":"Reduktion",
    "Endkappe":"Endkappe","Anbohrbruecke":"Anbohrbruecke","Flanschverbindung":"Flanschverbindung"}

def grayscale_png(path, rows):
    def chunk(tag,data):
        return struct.pack(">I",len(data))+tag+data+struct.pack(">I",zlib.crc32(tag+data)&0xffffffff)
    payload=b"".join(b"\x00"+bytes(row) for row in rows)
    path.write_bytes(b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",SIZE,SIZE,8,0,0,0,0))+
                     chunk(b"IDAT",zlib.compress(payload))+chunk(b"IEND",b""))

WEATHER=("clear","overcast","wet","dusk")
CAMERA_MODES=("clean","handheld","glare","wide_angle")
EXPOSURE_MODES=("normal","underexposed","overexposed","shadow_contrast")
LENS_MODES=("clean","dust","mud","water_smear")

def capture_conditions(index,split_index):
    # Four consecutive groups of four span every weather/camera combination.
    # Rotate across splits as well so tiny smoke datasets do not share a
    # one-to-one mapping between rain, darkness and optical defects.
    return WEATHER[index%4],CAMERA_MODES[(index%4+index//4+split_index)%4]

def capture_lighting_profile(index,split_index,weather):
    # Rotate lighting independently of the geometry RNG. Each daylight
    # weather sees both profiles within eight samples in every split.
    # Keep dusk untouched: V52 did not test a brighter dusk profile.
    if weather=="dusk":return "original"
    return "diffuse_v52" if (index//4+index%4+split_index)%2==0 else "original"

def capture_schedule_self_test():
    for split_index in range(3):
        pairs=[capture_conditions(i,split_index) for i in range(16)]
        assert len(set(pairs))==16
        assert all(pairs.count(pair)==1 for pair in set(pairs))
        for weather in WEATHER:
            modes=[capture_lighting_profile(i,split_index,weather)
                   for i in range(32) if capture_conditions(i,split_index)[0]==weather]
            assert set(modes)==({"original"} if weather=="dusk" else {"original","diffuse_v52"})
            if weather!="dusk":assert modes.count("original")==modes.count("diffuse_v52")
    print("CAPTURE_CONDITIONS_FACTORIAL_OK",flush=True)
    print("CAPTURE_LIGHTING_PROFILES_OK",flush=True)

def rgb_png(path,rgb):
    h,w,_=rgb.shape
    def chunk(tag,data):
        return struct.pack(">I",len(data))+tag+data+struct.pack(">I",zlib.crc32(tag+data)&0xffffffff)
    payload=b"".join(b"\x00"+row.tobytes() for row in rgb)
    path.write_bytes(b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",w,h,8,2,0,0,0))+
                     chunk(b"IDAT",zlib.compress(payload))+chunk(b"IEND",b""))

def blur_capture(image,labels,axes,radius):
    # Separable triangular PSF for motion or approximate optical defocus.
    # Propagate ignore labels through every tap on both axes; never label a
    # mixture of different fitting instances as a single sharp object.
    if radius not in (1,2,3) or tuple(axes) not in ((0,),(1,),(0,1)):
        raise ValueError("Invalid blur kernel")
    mask=labels.copy()
    weights=radius+1-np.abs(np.arange(-radius,radius+1))
    for axis in axes:
        coord=np.arange(mask.shape[axis])
        frames=[];consistent=np.ones(mask.shape,dtype=bool)
        for offset in range(-radius,radius+1):
            idx=np.clip(coord+offset,0,len(coord)-1)
            frames.append(np.take(image,idx,axis=axis))
            consistent &= np.take(mask,idx,axis=axis)==mask
        image=np.average(frames,axis=0,weights=weights)
        mask[~consistent]=255
    return image,mask

def camera_effect(rgb,labels,mode,seed):
    """Approximate phone capture, with shared geometric warp for RGB and labels."""
    if mode not in CAMERA_MODES:raise ValueError("Unknown camera mode")
    if mode=="clean":return rgb.copy(),labels.copy()
    rng=np.random.default_rng(seed)
    h,w=labels.shape
    yy,xx=np.indices((h,w),dtype=np.float32)
    image=rgb.astype(np.float32)/255
    mask=labels.copy()
    if mode=="wide_angle":
        # Inverse radial distortion. Bilinear RGB, nearest-neighbor class IDs.
        nx=(xx-(w-1)/2)/(w/2);ny=(yy-(h-1)/2)/(h/2)
        distortion=rng.uniform(-.085,.085)
        # A phone crops the barrel-corrected sensor footprint. Use the same
        # inverse map for labels and RGB; the corners stay inside the sensor.
        crop=1/(1+2*max(0.,distortion))
        nx*=crop;ny*=crop
        scale=1+distortion*(nx*nx+ny*ny)
        sx=(w-1)/2+nx*scale*w/2;sy=(h-1)/2+ny*scale*h/2
        valid=(sx>=0)&(sx<=w-1)&(sy>=0)&(sy<=h-1)
        sx=np.clip(sx,0,w-1);sy=np.clip(sy,0,h-1)
        x0=np.floor(sx).astype(int);y0=np.floor(sy).astype(int)
        x1=np.minimum(x0+1,w-1);y1=np.minimum(y0+1,h-1)
        dx=(sx-x0)[...,None];dy=(sy-y0)[...,None]
        image=(1-dy)*((1-dx)*image[y0,x0]+dx*image[y0,x1])+dy*((1-dx)*image[y1,x0]+dx*image[y1,x1])
        mask=labels[np.rint(sy).astype(int),np.rint(sx).astype(int)].copy()
        # Ignore mixed-class interpolation at edges, and areas outside source.
        ambiguous=(labels[y0,x0]!=labels[y0,x1])|(labels[y0,x0]!=labels[y1,x0])|(labels[y0,x0]!=labels[y1,x1])
        mask[~valid|ambiguous]=255;image[~valid]=0
        vignette=np.clip(1-.12*(nx*nx+ny*ny),.7,1)
        image*=vignette[...,None]
    elif mode=="handheld":
        # Motion smear across adjacent samples; don't teach mixed labels.
        axis=int(rng.integers(0,2))
        radius=1 if rng.random()<.8 else int(rng.integers(2,4))
        # A separate two-axis defocus challenge represents failed phone
        # autofocus. It is an image-space approximation, not calibrated optics.
        axes=(0,1) if rng.random()<.30 else (axis,)
        image,mask=blur_capture(image,labels,axes,radius)
    elif mode=="glare":
        # Veiling flare follows bright areas in the actual frame. Dark
        # interiors should not acquire a luminous disk at a random location.
        luma=image@np.array([.2126,.7152,.0722],dtype=np.float32)
        bright=np.maximum(luma-.65,0)**3
        total=bright.sum()
        if total>1e-6:
            gx=float((bright*xx).sum()/total);gy=float((bright*yy).sum()/total)
            radius=rng.uniform(.25,.55)*max(w,h)
            glow=np.exp(-((xx-gx)**2+(yy-gy)**2)/(2*radius**2))
            strength=min(.22,2.*float(bright.mean())**.5)*glow
            image=image*(1-strength[...,None])+strength[...,None]
    # Approximate phone ISP: percentile-based metering, shadow recovery,
    # highlight compression, white balance and signal-dependent sensor noise.
    # All are photometric only; semantic boundaries stay unchanged.
    luminance=np.clip(image@np.array([.2126,.7152,.0722],dtype=np.float32),0,1)
    meter=float(np.percentile(luminance,55))
    gain=np.clip(.43/max(.075,meter),.78,1.38)*rng.uniform(.91,1.09)
    image=np.clip(image*gain,0,1.6)
    # Cycles has already tone-mapped the frame. Only compress the newly
    # gained highlights so bright sky and road markings retain contrast.
    shoulder=np.maximum(image-.88,0)
    image=np.minimum(image,.88)+shoulder/(1+4.0*shoulder)
    shadows=np.clip(1-image/.40,0,1)
    image+=rng.uniform(.005,.028)*shadows
    # Correlated color temperature, with a much smaller independent green
    # tint. Independent channel gains made neutral skies green or magenta.
    warmth=rng.uniform(-.03,.03)
    image*=np.array([1+warmth,rng.uniform(.991,1.009),1-warmth])
    # Shot/read noise is larger in underexposed, handheld frames.
    strength=.010 if mode!="handheld" else .019
    sigma=strength*(.65+.70*np.sqrt(np.maximum(image,0)))+ .006*(meter<.19)
    image+=rng.normal(0,1,size=image.shape)*sigma
    # Subtle chroma subsampling approximation with no spatial label warp.
    luma=image@np.array([.2126,.7152,.0722],dtype=np.float32)
    chroma=image-luma[...,None]
    chroma=(chroma+np.roll(chroma,1,axis=1)+np.roll(chroma,-1,axis=1))/3
    # Do not wrap color across the opposite image border.
    chroma[:,0]=image[:,0]-luma[:,0,None]
    chroma[:,-1]=image[:,-1]-luma[:,-1,None]
    image=luma[...,None]+chroma
    image=np.clip(np.rint(image*255),0,255).astype(np.uint8)
    return image,mask

def normal_capture_meter(rgb):
    """Bounded simulated phone metering on clean, normally exposed renders.

    Use a central image region only, not semantic masks or object identities.
    Keep dark materials dark relative to neighbours and preserve the original
    geometry. Intentional exposure stress bypasses this correction.
    """
    if rgb.ndim!=3 or rgb.shape[2]!=3 or rgb.dtype!=np.uint8:
        raise ValueError("Invalid RGB frame")
    image=rgb.astype(np.float32)/255.
    h,w=rgb.shape[:2]
    region=image[h//4:h-h//4,w//4:w-w//4]
    luma=region@np.array([.2126,.7152,.0722],dtype=np.float32)
    median=float(np.percentile(luma,55))
    # Do not brighten black/no-signal images into fabricated evidence.
    if median<.055 or median>=.32:return rgb.copy()
    gain=min(1.65,.32/median)
    # A monotonic shoulder preserves highlight ordering, without per-channel
    # clipping or contrast reversal. White remains white.
    brightness=image.max(axis=-1,keepdims=True)
    adjusted=image*(gain/(1+(gain-1)*brightness))
    return np.clip(np.rint(adjusted*255),0,255).astype(np.uint8)


def exposure_stress(rgb,labels,mode,seed):
    """Photometric challenge independent of utility class and optical warp."""
    if mode not in EXPOSURE_MODES:raise ValueError("Unknown exposure mode")
    if mode=="normal":return rgb.copy(),labels.copy()
    rng=np.random.default_rng(seed+921043)
    # Approximate linear-light gain on display-encoded renders.
    image=(rgb.astype(np.float32)/255.)**2.2
    if mode=="underexposed":
        image*=2**rng.uniform(-2.5,-1.2)
        image+=rng.normal(0,.0018,size=image.shape)
    elif mode=="overexposed":
        image*=2**rng.uniform(.8,1.8)
    else:
        # Broad directional shadow, with a soft transition instead of an
        # artificial rectangular black patch. Preserve image geometry.
        h,w=labels.shape
        y,x=np.indices((h,w),dtype=np.float32)
        angle=rng.uniform(0,2*math.pi)
        axis=(x/w-.5)*math.cos(angle)+(y/h-.5)*math.sin(angle)
        shade=1/(1+np.exp(np.clip((axis-rng.uniform(-.25,.25))*rng.uniform(12,25),-40,40)))
        image*=1-shade[...,None]*rng.uniform(.65,.88)
    out=np.rint(np.clip(image,0,1)**(1/2.2)*255).astype(np.uint8)
    # Pixels with no usable signal are unknown, not background or invented
    # semantic detail. Other pixels retain their original labels.
    lost=(out.max(axis=2)<=4)|(out.min(axis=2)>=253)
    mask=labels.copy();mask[lost]=255
    return out,mask

def lens_stress(rgb,labels,mode,seed):
    """Approximate near-lens contamination in image space, not calibrated optics."""
    if mode not in LENS_MODES:raise ValueError("Unknown lens mode")
    if mode=="clean":return rgb.copy(),labels.copy()
    rng=np.random.default_rng(seed+713021)
    h,w=labels.shape
    yy,xx=np.indices((h,w),dtype=np.float32)
    image=rgb.astype(np.float32)/255.
    opacity=np.zeros((h,w),dtype=np.float32)
    count={"dust":7,"mud":3,"water_smear":2}[mode]
    for _ in range(count):
        x=rng.uniform(.08,.92)*w;y=rng.uniform(.08,.92)*h
        rx=rng.uniform(.025,.065)*w if mode=="dust" else rng.uniform(.07,.17)*w
        ry=rx*rng.uniform(.55,1.35) if mode!="water_smear" else rx*rng.uniform(1.6,2.7)
        a=rng.uniform(0,math.tau)
        u=(xx-x)*math.cos(a)+(yy-y)*math.sin(a)
        v=-(xx-x)*math.sin(a)+(yy-y)*math.cos(a)
        q=(u/rx)**2+(v/ry)**2
        peak={"dust":.40,"mud":.93,"water_smear":.65}[mode]
        patch=np.exp(-q*1.7)*rng.uniform(peak*.75,peak)
        opacity=1-(1-opacity)*(1-patch)
    if mode=="water_smear":
        blurred,_=blur_capture(image,labels,(0,1),3)
        overlay=.82*blurred+.18
    else:
        color=(.22,.19,.15) if mode=="dust" else (.24,.14,.08)
        overlay=np.array(color,dtype=np.float32)
    result=image*(1-opacity[...,None])+overlay*opacity[...,None]
    mask=labels.copy()
    # Strong contamination is unknown, not a new foreground class or an
    # apparently reliable feature for spatial tracking.
    mask[opacity>=.30]=255
    return np.clip(np.rint(result*255),0,255).astype(np.uint8),mask

def apply_camera(path,rows,mode,seed,exposure_mode="normal",lens_mode="clean"):
    im=bpy.data.images.load(str(path.resolve()),check_existing=False)
    try:
        # Keep display-encoded RGB values for the approximate camera simulation.
        im.colorspace_settings.name="Non-Color"
        w,h=im.size
        if (w,h)!=(SIZE,SIZE):raise RuntimeError("Unexpected RGB dimensions")
        flat=np.empty(w*h*4,dtype=np.float32);im.pixels.foreach_get(flat)
        rgb=np.clip(np.rint(flat.reshape(h,w,4)[::-1,:,:3]*255),0,255).astype(np.uint8)
    finally:
        bpy.data.images.remove(im)
    rgb,mask=camera_effect(rgb,np.asarray(rows,dtype=np.uint8),mode,seed)
    if mode=="clean" and exposure_mode=="normal":
        rgb=normal_capture_meter(rgb)
    rgb,mask=exposure_stress(rgb,mask,exposure_mode,seed)
    rgb,mask=lens_stress(rgb,mask,lens_mode,seed)
    rgb_png(path,rgb)
    return mask.tolist()

def camera_self_test():
    labels=np.zeros((32,32),dtype=np.uint8);labels[:,16:]=18
    rgb=np.repeat((labels*10)[...,None],3,axis=-1)
    for mode in CAMERA_MODES:
        a,b=camera_effect(rgb,labels,mode,123)
        c,d=camera_effect(rgb,labels,mode,123)
        assert np.array_equal(a,c) and np.array_equal(b,d)
        assert a.shape==(32,32,3) and b.shape==(32,32)
        assert set(np.unique(b))<={0,18,255}
        if mode=="clean":assert np.array_equal(a,rgb) and np.array_equal(b,labels)
        elif mode=="handheld":assert 255 in b or np.array_equal(b,labels)
        elif mode=="glare":assert np.array_equal(b,labels)
        elif mode=="wide_angle":
            assert b[0,0]==labels[0,0] and b[-1,-1]==labels[-1,-1]
    # A two-axis point spread must invalidate corners touching a different
    # object, not just horizontal/vertical boundaries. Same replay for IDs.
    patch=np.zeros((32,32),dtype=np.uint8);patch[8:24,8:24]=3
    color=np.repeat((patch>0)[...,None],3,axis=-1).astype(np.float32)
    blurred,mask=blur_capture(color,patch,(0,1),2)
    assert mask[6,6]==255 and mask[9,9]==255 and mask[16,16]==3
    assert mask[3,3]==0 and 0<blurred[7,7,0]<1
    assert np.array_equal(mask,blur_capture(np.zeros_like(color),patch,(0,1),2)[1])
    # Normal capture metering is bounded, deterministic and photometric only.
    dark=np.full((32,32,3),36,dtype=np.uint8)
    lit=normal_capture_meter(dark)
    assert 36<lit.mean()<=36*1.65+1
    assert np.array_equal(lit,normal_capture_meter(dark))
    for value in (0,8,120,255):
        flat=np.full_like(dark,value)
        assert np.array_equal(flat,normal_capture_meter(flat))
    ramp=np.tile(np.arange(32,dtype=np.uint8)*4,(32,1))
    ramp=np.repeat(ramp[...,None],3,axis=-1)
    assert np.all(np.diff(normal_capture_meter(ramp)[0,:,0].astype(int))>=0)
    print("NORMAL_CAPTURE_METER_FIXTURES_OK",flush=True)
    gray=np.full((32,32,3),120,dtype=np.uint8)
    for mode in EXPOSURE_MODES:
        a,b=exposure_stress(gray,labels,mode,123)
        c,d=exposure_stress(gray,labels,mode,123)
        assert np.array_equal(a,c) and np.array_equal(b,d)
        assert np.all((b==labels)|(b==255))
        if mode=="normal":assert np.array_equal(a,gray)
        elif mode=="underexposed":assert a.mean()<gray.mean()
        elif mode=="overexposed":assert a.mean()>gray.mean()
        else:assert a.std()>0 and a.mean()<gray.mean()
    for mode in LENS_MODES:
        a,b=lens_stress(gray,labels,mode,123)
        c,d=lens_stress(gray,labels,mode,123)
        assert np.array_equal(a,c) and np.array_equal(b,d)
        assert np.all((b==labels)|(b==255))
        if mode=="clean":assert np.array_equal(a,gray) and np.array_equal(b,labels)
        else:
            assert not np.array_equal(a,gray)
            assert np.any(b==255) and np.any(b!=255)
    print("CAMERA_EFFECTS_SELF_TEST_OK",flush=True)

def build(seed,closed=False,view="overview",weather="clear",visit=0,partial=False,lighting_profile="original",target_form=None):
    # Opt-in rare-fitting experiment. Default scene generation is unchanged.
    # A target is a preference, not permission to violate catalogue or clearance rules.
    if target_form not in (None,"Reduktion","T_Stueck","Anbohrbruecke"):
        raise ValueError("Unsupported targeted form")
    if target_form is not None and (closed or partial):
        raise ValueError("Targeted forms require an open trench")
    target_placed=False
    if weather not in WEATHER:raise ValueError("Unknown weather")
    if lighting_profile not in ("original","diffuse_v52"):raise ValueError("Unknown lighting profile")
    if weather=="dusk" and lighting_profile!="original":raise ValueError("Diffuse dusk profile not validated")
    if closed and partial:raise ValueError("Conflicting trench states")
    rng=random.Random(seed)
    wr=random.Random(seed+703179+visit*100003)
    mr=random.Random(seed+320039+visit*100019)
    cr=random.Random(seed+510047+visit*100043)
    urban=random.Random(seed+890219)
    trench=random.Random(seed+230713)
    env=random.Random(seed+730019)
    surface_rng=random.Random(seed+931031)
    detail=random.Random(seed+731893)
    architecture=random.Random(seed+451039)
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.object.delete(use_global=False)
    # Deleted objects leave meshes holding material users across visits.
    for blocks in (bpy.data.meshes,bpy.data.cameras,bpy.data.lights):
        for block in list(blocks):
            if block.users==0:blocks.remove(block)
    for material in list(bpy.data.materials):
        if material.users==0:bpy.data.materials.remove(material)
    palette=[(.3,.4,.5),(.45,.32,.24),(.2,.22,.24),(.42,.42,.39),
             (.045,.048,.050),(.29,.275,.25),(.24,.23,.21),(.48,.39,.27),
             (.20,.145,.09),(.24,.18,.12),(.23,.17,.115),(.29,.23,.17),
             (.025,.025,.03),(.65,.15,.035),(.025,.20,.48),(.27,.29,.31),
             (.12,.12,.12),(.25,.19,.12),(.09,.10,.11),(.65,.27,.03),
             (.68,.43,.035),(.26,.19,.1),(.07,.22,.045)]
    mats=[]
    for i,color in enumerate(palette):
        m=bpy.data.materials.new("class_%d"%i);m.use_nodes=True
        nodes=m.node_tree.nodes;links=m.node_tree.links
        p=nodes.get("Principled BSDF")
        c=tuple(min(1,v*rng.uniform(.7,1.3)) for v in color)
        p.inputs["Base Color"].default_value=(*c,1)
        p.inputs["Roughness"].default_value=rng.uniform(.45,.95)
        if weather=="wet" and i in (4,5,6,7,8,9,10,11,18):
            c=tuple(v*wr.uniform(.55,.78) for v in c)
            p.inputs["Base Color"].default_value=(*c,1)
            p.inputs["Roughness"].default_value=wr.uniform(.16,.42)
        noise=nodes.new("ShaderNodeTexNoise")
        # World-space textures maintain a physical scale across different meshes.
        geometry=nodes.new("ShaderNodeNewGeometry")
        position=geometry.outputs["Position"]
        links.new(position,noise.inputs["Vector"])
        noise.inputs["Scale"].default_value={4:95,6:32,7:85,8:15,9:18,10:12}.get(i,8)
        noise.inputs["Detail"].default_value=4.
        noise.inputs["Roughness"].default_value=.7
        ramp=nodes.new("ShaderNodeValToRGB")
        ramp.color_ramp.elements[0].color=(*(v*.55 for v in c),1)
        ramp.color_ramp.elements[1].color=(*(min(1,v*1.35) for v in c),1)
        links.new(noise.outputs["Fac"],ramp.inputs["Fac"])
        links.new(ramp.outputs["Color"],p.inputs["Base Color"])
        bump=nodes.new("ShaderNodeBump");bump.inputs["Strength"].default_value=.22
        bump.inputs["Distance"].default_value=.04
        links.new(noise.outputs["Fac"],bump.inputs["Height"])
        links.new(bump.outputs["Normal"],p.inputs["Normal"])
        if i in (1,5):
            # Real-world scale mortar/paver joints; facade runs in the YZ plane.
            brick=nodes.new("ShaderNodeTexBrick")
            vector=position
            if i==1:
                xyz=nodes.new("ShaderNodeSeparateXYZ");uv=nodes.new("ShaderNodeCombineXYZ")
                links.new(position,xyz.inputs[0])
                links.new(xyz.outputs["Y"],uv.inputs["X"])
                links.new(xyz.outputs["Z"],uv.inputs["Y"])
                vector=uv.outputs[0]
            links.new(vector,brick.inputs["Vector"])
            brick.inputs["Scale"].default_value=1.
            brick.inputs["Brick Width"].default_value=surface_rng.uniform(.21,.26) if i==1 else surface_rng.uniform(.14,.26)
            brick.inputs["Row Height"].default_value=surface_rng.uniform(.065,.085) if i==1 else surface_rng.uniform(.085,.15)
            brick.inputs["Mortar Size"].default_value=surface_rng.uniform(.003,.008)
            brick.inputs["Color1"].default_value=(*c,1)
            brick.inputs["Color2"].default_value=(*(v*.72 for v in c),1)
            brick.inputs["Mortar"].default_value=(.09,.085,.075,1)
            links.new(brick.outputs["Color"],p.inputs["Base Color"])
            links.new(brick.outputs["Fac"],bump.inputs["Height"])
            bump.invert=True
            bump.inputs["Distance"].default_value=.009
        if i==6:
            # Angular gravel aggregate with noise-driven color and relief.
            gravel=nodes.new("ShaderNodeTexVoronoi")
            links.new(position,gravel.inputs["Vector"])
            gravel.inputs["Scale"].default_value=48.
            links.new(gravel.outputs["Distance"],ramp.inputs["Fac"])
            links.new(gravel.outputs["Distance"],bump.inputs["Height"])
            bump.inputs["Distance"].default_value=.018
        if i in (12,13,14,15,16,17):
            bump.inputs["Strength"].default_value=.05
            bump.inputs["Distance"].default_value=.004
        if i==18:
            p.inputs["Metallic"].default_value=.55
        if i in (1,3,4,5,6,7,8,9,10,11,18,22):
            # Layer broad wear/dirt variations over the fine aggregate or joints.
            macro=nodes.new("ShaderNodeTexNoise")
            links.new(position,macro.inputs["Vector"])
            macro.inputs["Scale"].default_value=surface_rng.uniform(.65,2.4)
            macro.inputs["Detail"].default_value=3.
            tint=nodes.new("ShaderNodeValToRGB")
            tint.color_ramp.elements[0].color=(.54,.48,.41,1)
            tint.color_ramp.elements[1].color=(1.,.98,.93,1)
            links.new(macro.outputs["Fac"],tint.inputs[0])
            existing=p.inputs["Base Color"].links[0].from_socket
            mix=nodes.new("ShaderNodeMixRGB");mix.blend_type="MULTIPLY"
            mix.inputs[0].default_value=surface_rng.uniform(.27,.65)
            links.new(existing,mix.inputs[1]);links.new(tint.outputs[0],mix.inputs[2])
            links.new(mix.outputs[0],p.inputs["Base Color"])
        if i in (4,6,7,8,9,10,11):
            # Two independent physical scales: broad damp/compacted patches
            # and fine angular mineral grain. Avoid identical smooth surfaces.
            fine=nodes.new("ShaderNodeTexNoise")
            fine.inputs["Scale"].default_value={4:180,6:65,7:245,8:95,9:115,10:95,11:130}[i]
            fine.inputs["Detail"].default_value=2.5
            links.new(position,fine.inputs["Vector"])
            grains=nodes.new("ShaderNodeTexVoronoi")
            grains.inputs["Scale"].default_value={4:150,6:42,7:220,8:75,9:90,10:75,11:110}[i]
            links.new(position,grains.inputs["Vector"])
            mineral=nodes.new("ShaderNodeValToRGB")
            mineral.color_ramp.elements[0].position=.16
            mineral.color_ramp.elements[0].color=(.42,.39,.35,1)
            mineral.color_ramp.elements[1].position=.68
            mineral.color_ramp.elements[1].color=(1.,.98,.93,1)
            links.new(grains.outputs["Distance"],mineral.inputs[0])
            existing=p.inputs["Base Color"].links[0].from_socket
            mult=nodes.new("ShaderNodeMixRGB");mult.blend_type="MULTIPLY"
            mult.inputs[0].default_value=.48
            links.new(existing,mult.inputs[1]);links.new(mineral.outputs[0],mult.inputs[2])
            links.new(mult.outputs[0],p.inputs["Base Color"])
            second=nodes.new("ShaderNodeBump")
            second.inputs["Strength"].default_value=.36
            second.inputs["Distance"].default_value=.0025 if i in (4,7) else .009
            links.new(fine.outputs["Fac"],second.inputs["Height"])
            links.new(bump.outputs["Normal"],second.inputs["Normal"])
            links.new(second.outputs["Normal"],p.inputs["Normal"])
            bump.inputs["Distance"].default_value=.006 if i in (4,7) else .024
        if i in (1,3,4,8,9,10,11):
            # A patch of paste, binder or compacted soil shares one moisture
            # field across color and specular response at grazing angles.
            wear=nodes.new("ShaderNodeMapRange")
            wet=weather=="wet"
            wear.inputs["From Min"].default_value=.25
            wear.inputs["From Max"].default_value=.72
            wear.inputs["To Min"].default_value=.18 if wet else .54
            wear.inputs["To Max"].default_value=.62 if wet else .94
            links.new(macro.outputs["Fac"],wear.inputs["Value"])
            links.new(wear.outputs["Result"],p.inputs["Roughness"])
        if i in (7,8,9,10):
            # Visible mottling follows the physical sand/soil, independent of
            # its role as a trench wall or floor in the semantic mask.
            mottling=nodes.new("ShaderNodeTexNoise")
            mottling.inputs["Scale"].default_value=17 if i==7 else 9
            mottling.inputs["Detail"].default_value=4.
            links.new(position,mottling.inputs["Vector"])
            grains=nodes.new("ShaderNodeValToRGB")
            grains.color_ramp.elements[0].position=.28
            grains.color_ramp.elements[1].position=.73
            grains.color_ramp.elements[0].color=(.42,.37,.31,1)
            grains.color_ramp.elements[1].color=(1.,.96,.89,1)
            links.new(mottling.outputs["Fac"],grains.inputs[0])
            tint=nodes.new("ShaderNodeMixRGB");tint.blend_type="MULTIPLY"
            tint.inputs[0].default_value=.82
            links.new(p.inputs["Base Color"].links[0].from_socket,tint.inputs[1])
            links.new(grains.outputs[0],tint.inputs[2])
            links.new(tint.outputs[0],p.inputs["Base Color"])
        if i==8:
            # Decimetre clods remain visible across an open field at phone
            # resolution. Use the same boundaries for creases and albedo.
            # A continuous cellular edge pattern resembles paving. Broken
            # clumps of varied sizes leave areas of fine, level earth between.
            clumps=nodes.new("ShaderNodeTexNoise")
            clumps.inputs["Scale"].default_value=7.5
            clumps.inputs["Detail"].default_value=3.5
            clumps.inputs["Roughness"].default_value=.68
            clumps.inputs["Distortion"].default_value=.32
            links.new(position,clumps.inputs["Vector"])
            relief=nodes.new("ShaderNodeValToRGB")
            relief.color_ramp.interpolation="EASE"
            relief.color_ramp.elements[0].position=.38
            relief.color_ramp.elements[0].color=(.13,.105,.09,1)
            relief.color_ramp.elements[1].position=.60
            links.new(clumps.outputs["Fac"],relief.inputs[0])
            clods=nodes.new("ShaderNodeMixRGB");clods.blend_type="MULTIPLY"
            clods.inputs[0].default_value=.93
            links.new(p.inputs["Base Color"].links[0].from_socket,clods.inputs[1])
            links.new(relief.outputs[0],clods.inputs[2])
            links.new(clods.outputs[0],p.inputs["Base Color"])
            creases=nodes.new("ShaderNodeBump")
            creases.inputs["Strength"].default_value=.55;creases.inputs["Distance"].default_value=.012
            links.new(p.inputs["Normal"].links[0].from_socket,creases.inputs["Normal"])
            links.new(relief.outputs[0],creases.inputs["Height"])
            links.new(creases.outputs[0],p.inputs["Normal"])
        if i in (8,10):
            # V46: irregular sediment lenses and mineral inclusions on exposed
            # soil. World-space shading only: no displaced wall, changed volume,
            # or label-dependent geometry. Use independent site-local variation.
            soil_appearance=random.Random(seed+835091+i*719)
            stretch=nodes.new("ShaderNodeVectorMath");stretch.operation="MULTIPLY"
            stretch.inputs[1].default_value=(2.0,soil_appearance.uniform(1.5,2.8),
                                               soil_appearance.uniform(12.,19.))
            links.new(position,stretch.inputs[0])
            sediment=nodes.new("ShaderNodeTexNoise")
            sediment.inputs["Scale"].default_value=1.
            sediment.inputs["Detail"].default_value=3.
            sediment.inputs["Roughness"].default_value=.67
            sediment.inputs["Distortion"].default_value=.45
            links.new(stretch.outputs["Vector"],sediment.inputs["Vector"])
            strata=nodes.new("ShaderNodeValToRGB")
            strata.color_ramp.interpolation="EASE"
            strata.color_ramp.elements[0].position=.25
            strata.color_ramp.elements[0].color=(.58,.48,.37,1)
            strata.color_ramp.elements[1].position=.77
            strata.color_ramp.elements[1].color=(1.,.98,.93,1)
            strata.color_ramp.elements.new(.53).color=(.83,.77,.66,1)
            links.new(sediment.outputs["Fac"],strata.inputs[0])
            # Stronger horizontal sediment variation on steep cut surfaces,
            # subtle on level soil. No exact painted stripes at class borders.
            axis=nodes.new("ShaderNodeSeparateXYZ")
            links.new(geometry.outputs["True Normal"],axis.inputs[0])
            vertical=nodes.new("ShaderNodeMath");vertical.operation="ABSOLUTE"
            links.new(axis.outputs["Z"],vertical.inputs[0])
            slope=nodes.new("ShaderNodeMapRange");slope.clamp=True
            slope.inputs["From Min"].default_value=0.
            slope.inputs["From Max"].default_value=1.
            slope.inputs["To Min"].default_value=.65
            slope.inputs["To Max"].default_value=.15
            links.new(vertical.outputs[0],slope.inputs["Value"])
            layers=nodes.new("ShaderNodeMixRGB");layers.blend_type="MULTIPLY"
            links.new(slope.outputs["Result"],layers.inputs[0])
            links.new(p.inputs["Base Color"].links[0].from_socket,layers.inputs[1])
            links.new(strata.outputs[0],layers.inputs[2])
            links.new(layers.outputs[0],p.inputs["Base Color"])
            # Small contrasting mineral inclusions with a shared albedo and
            # normal field. Mask the isolated cell cores with coarse noise
            # so the surface does not resemble evenly spaced dots.
            mineral_cells=nodes.new("ShaderNodeTexVoronoi")
            mineral_cells.inputs["Scale"].default_value=soil_appearance.uniform(45.,72.)
            links.new(position,mineral_cells.inputs["Vector"])
            mineral_mask=nodes.new("ShaderNodeMapRange");mineral_mask.clamp=True
            mineral_mask.inputs["From Min"].default_value=.10
            mineral_mask.inputs["From Max"].default_value=.27
            mineral_mask.inputs["To Min"].default_value=1.
            mineral_mask.inputs["To Max"].default_value=0.
            links.new(mineral_cells.outputs["Distance"],mineral_mask.inputs["Value"])
            scatter=nodes.new("ShaderNodeMath");scatter.operation="MULTIPLY"
            links.new(mineral_mask.outputs["Result"],scatter.inputs[0])
            links.new(mottling.outputs["Fac"],scatter.inputs[1])
            mineral_tint=nodes.new("ShaderNodeMixRGB")
            mineral_tint.inputs[2].default_value=(.24,.20,.15,1) if weather=="wet" else (.38,.33,.26,1)
            links.new(scatter.outputs[0],mineral_tint.inputs[0])
            links.new(p.inputs["Base Color"].links[0].from_socket,mineral_tint.inputs[1])
            links.new(mineral_tint.outputs[0],p.inputs["Base Color"])
            mineral_relief=nodes.new("ShaderNodeBump")
            mineral_relief.inputs["Strength"].default_value=.24
            mineral_relief.inputs["Distance"].default_value=.002
            links.new(scatter.outputs[0],mineral_relief.inputs["Height"])
            links.new(p.inputs["Normal"].links[0].from_socket,mineral_relief.inputs["Normal"])
            links.new(mineral_relief.outputs["Normal"],p.inputs["Normal"])
        if i in (3,5,18):
            # V47: material-specific weathering, using site-stable coordinates.
            # Mineral deposits on masonry and non-metallic oxide on iron are
            # separate physical appearances; no new geometry or semantic labels.
            age_rng=random.Random(seed+925719+i*321)
            age_noise=nodes.new("ShaderNodeTexNoise")
            age_noise.inputs["Scale"].default_value=age_rng.uniform(5.,12.) if i==18 else age_rng.uniform(2.,5.)
            age_noise.inputs["Detail"].default_value=4.
            age_noise.inputs["Roughness"].default_value=.72
            links.new(position,age_noise.inputs["Vector"])
            age_mask=nodes.new("ShaderNodeMapRange");age_mask.clamp=True
            age_mask.inputs["From Min"].default_value=age_rng.uniform(.48,.58)
            age_mask.inputs["From Max"].default_value=.79
            age_mask.inputs["To Max"].default_value=.85 if i==18 else .55
            links.new(age_noise.outputs["Fac"],age_mask.inputs["Value"])
            age_color=nodes.new("ShaderNodeMixRGB")
            # Rust on iron, pale mineral deposits on concrete/stone.
            age_color.inputs[2].default_value=(.19,.073,.028,1) if i==18 else (.43,.40,.34,1)
            links.new(age_mask.outputs["Result"],age_color.inputs[0])
            links.new(p.inputs["Base Color"].links[0].from_socket,age_color.inputs[1])
            links.new(age_color.outputs[0],p.inputs["Base Color"])
            if i==18:
                # Oxide is dielectric: reduce metal response where it forms.
                oxide=nodes.new("ShaderNodeMapRange");oxide.clamp=True
                oxide.inputs["To Min"].default_value=.55
                oxide.inputs["To Max"].default_value=.06
                links.new(age_mask.outputs["Result"],oxide.inputs["Value"])
                links.new(oxide.outputs["Result"],p.inputs["Metallic"])
            pores=nodes.new("ShaderNodeTexNoise")
            pores.inputs["Scale"].default_value=160. if i==18 else 110.
            pores.inputs["Detail"].default_value=2.
            links.new(position,pores.inputs["Vector"])
            age_height=nodes.new("ShaderNodeMath");age_height.operation="MULTIPLY"
            links.new(age_mask.outputs["Result"],age_height.inputs[0])
            links.new(pores.outputs["Fac"],age_height.inputs[1])
            age_relief=nodes.new("ShaderNodeBump")
            age_relief.inputs["Strength"].default_value=.18
            age_relief.inputs["Distance"].default_value=.0007 if i==18 else .0012
            links.new(age_height.outputs[0],age_relief.inputs["Height"])
            links.new(p.inputs["Normal"].links[0].from_socket,age_relief.inputs["Normal"])
            links.new(age_relief.outputs["Normal"],p.inputs["Normal"])
        if i in (3,4,5):
            # V59: individually colored exposed mineral grains, at physical
            # millimetre scales rather than a texture tied to image pixels.
            # Keep macroscopic joints, weathering and geometry unchanged.
            grain_rng=random.Random(seed+119807+i*197)
            grain=nodes.new("ShaderNodeTexVoronoi")
            # Mean cell spacing roughly 4–12 mm, independent of resolution.
            grain.inputs["Scale"].default_value=grain_rng.uniform(85.,145.) if i==4 else grain_rng.uniform(145.,240.)
            links.new(position,grain.inputs["Vector"])
            core=nodes.new("ShaderNodeMapRange");core.clamp=True
            core.inputs["From Min"].default_value=.08
            core.inputs["From Max"].default_value=.38
            core.inputs["To Min"].default_value=1.
            core.inputs["To Max"].default_value=0.
            links.new(grain.outputs["Distance"],core.inputs["Value"])
            # A coarse exposure field interrupts individual grains; avoid
            # uniform speckle and preserve the original substrate color.
            exposure_mask=nodes.new("ShaderNodeTexNoise")
            exposure_mask.inputs["Scale"].default_value=grain_rng.uniform(9.,23.)
            exposure_mask.inputs["Detail"].default_value=2.
            links.new(position,exposure_mask.inputs["Vector"])
            visibility=nodes.new("ShaderNodeMath");visibility.operation="MULTIPLY"
            links.new(core.outputs["Result"],visibility.inputs[0])
            links.new(exposure_mask.outputs["Fac"],visibility.inputs[1])
            stone=nodes.new("ShaderNodeValToRGB")
            stone.color_ramp.elements[0].color=(.075,.068,.060,1) if i==4 else (.16,.15,.13,1)
            stone.color_ramp.elements[1].color=(.23,.22,.20,1) if i==4 else (.38,.35,.30,1)
            links.new(grain.outputs["Color"],stone.inputs[0])
            if weather=="wet":
                for element in stone.color_ramp.elements:
                    rgba=tuple(element.color)
                    element.color=(*(v*.72 for v in rgba[:3]),1.)
            strength=nodes.new("ShaderNodeMath");strength.operation="MULTIPLY"
            strength.inputs[1].default_value=.7 if i==4 else .42
            links.new(visibility.outputs[0],strength.inputs[0])
            if i==5:
                # The brick texture's Fac is 1 on mortar: exclude joints.
                no_mortar=nodes.new("ShaderNodeMath");no_mortar.operation="SUBTRACT"
                no_mortar.inputs[0].default_value=1.
                links.new(brick.outputs["Fac"],no_mortar.inputs[1])
                grain_mask=nodes.new("ShaderNodeMath");grain_mask.operation="MULTIPLY"
                links.new(strength.outputs[0],grain_mask.inputs[0])
                links.new(no_mortar.outputs[0],grain_mask.inputs[1])
                factor=grain_mask.outputs[0]
            else:factor=strength.outputs[0]
            aggregate_mix=nodes.new("ShaderNodeMixRGB")
            links.new(factor,aggregate_mix.inputs[0])
            links.new(p.inputs["Base Color"].links[0].from_socket,aggregate_mix.inputs[1])
            links.new(stone.outputs[0],aggregate_mix.inputs[2])
            links.new(aggregate_mix.outputs[0],p.inputs["Base Color"])
            aggregate_relief=nodes.new("ShaderNodeBump")
            aggregate_relief.inputs["Strength"].default_value=.22
            aggregate_relief.inputs["Distance"].default_value=.0008 if i==4 else .0004
            links.new(factor,aggregate_relief.inputs["Height"])
            links.new(p.inputs["Normal"].links[0].from_socket,aggregate_relief.inputs["Normal"])
            links.new(aggregate_relief.outputs["Normal"],p.inputs["Normal"])
        mats.append(m)
    # Finish variations are site-stable and independent of pipe diameters.
    # No imported textures, logos or fabricated manufacturer markings.
    utility_rng=random.Random(seed+689041)
    utility_detail={"striped_tubes":0,"surface_variants":0,"fitting_surface_variants":0,
                    "stripe_faces":0,"profile_band_faces":0,
                    "fitting_conditions":{},"weathered_materials":0,"corroded_materials":0,
                    "wet_fitting_materials":0,"wet_fitting_assemblies":0,
                    "partial_burial_count":0,"partial_burial_targets":[],
                    "valve_hex_heads":0,"saddle_hex_heads":0,"fitting_geometry_revision":54}
    def utility_finish(name,color,roughness,metal=0.):
        m=bpy.data.materials.new(name);m.use_nodes=True
        nd=m.node_tree.nodes;lk=m.node_tree.links
        p=nd.get("Principled BSDF")
        p.inputs["Roughness"].default_value=roughness
        p.inputs["Metallic"].default_value=metal
        pos=nd.new("ShaderNodeNewGeometry").outputs["Position"]
        noise=nd.new("ShaderNodeTexNoise")
        noise.inputs["Scale"].default_value=8.
        noise.inputs["Detail"].default_value=4.
        lk.new(pos,noise.inputs["Vector"])
        dirt=nd.new("ShaderNodeValToRGB")
        dirt.color_ramp.elements[0].position=.35
        dirt.color_ramp.elements[0].color=(*color,1)
        dirt.color_ramp.elements[1].position=.80
        dirt.color_ramp.elements[1].color=(.19,.13,.075,1)
        lk.new(noise.outputs["Fac"],dirt.inputs[0])
        lk.new(dirt.outputs[0],p.inputs["Base Color"])
        # Fine scratches and scuffs are shading only, never changed OD.
        fine=nd.new("ShaderNodeTexNoise")
        fine.inputs["Scale"].default_value=220.
        fine.inputs["Detail"].default_value=2.
        stretch=nd.new("ShaderNodeVectorMath");stretch.operation="MULTIPLY"
        stretch.inputs[1].default_value=(2.8,.22,2.8)
        lk.new(pos,stretch.inputs[0]);lk.new(stretch.outputs["Vector"],fine.inputs["Vector"])
        bump=nd.new("ShaderNodeBump")
        bump.inputs["Strength"].default_value=.18;bump.inputs["Distance"].default_value=.0008
        lk.new(fine.outputs["Fac"],bump.inputs["Height"]);lk.new(bump.outputs["Normal"],p.inputs["Normal"])
        finish_range=nd.new("ShaderNodeMapRange")
        finish_range.inputs["To Min"].default_value=max(.16,roughness-.27)
        finish_range.inputs["To Max"].default_value=.89
        lk.new(noise.outputs["Fac"],finish_range.inputs["Value"])
        lk.new(finish_range.outputs["Result"],p.inputs["Roughness"])
        utility_detail["surface_variants"]+=1
        return m
    dark_polymer=utility_finish("dark_PE_scuffed",(.025,.027,.029),.58)
    cable_finish=utility_finish("cable_sheath",utility_rng.choice([(.018,.019,.022),(.032,.030,.028),(.05,.024,.021)]),.64)
    duct_finish=utility_finish("duct_sheath",utility_rng.choice([(.68,.15,.025),(.52,.25,.055),(.035,.035,.038)]),.52)
    blue_stripe=utility_finish("water_blue_stripe",(.025,.16,.50),.57)
    yellow_stripe=utility_finish("gas_yellow_stripe",(.68,.48,.025),.57)
    blue_pipe=utility_finish("water_blue_polymer",(.026,.13,.38),.55)
    joint_finish=utility_finish("moulded_joint_housing",(.034,.035,.037),.70)
    seam_finish=utility_finish("joint_transition_band",(.065,.065,.060),.65)
    cast_finish=utility_finish("cast_housing",(.11,.14,.16),.64,.35)
    appearance={
        12:(cable_finish,None),
        13:(duct_finish,None),
        14:((dark_polymer,blue_stripe) if utility_rng.random()<.78 else (blue_pipe,None)),
        15:(dark_polymer,yellow_stripe if utility_rng.random()<.76 else None),
        16:(joint_finish,None),
        17:(dark_polymer,None)}
    def utility_skin(obj,label,stripe_faces=()):
        if label not in appearance:return obj
        base,stripe=appearance[label]
        obj.data.materials.clear();obj.data.materials.append(base)
        ids=list(stripe_faces)
        if stripe is not None and ids:
            obj.data.materials.append(stripe)
            for i in ids:obj.data.polygons[i].material_index=1
            utility_detail["striped_tubes"]+=1;utility_detail["stripe_faces"]+=len(ids)
        return obj
    # Curvature is restricted to the approach, outside all fitting envelopes.
    # y is arc length along the original centreline, not a projected length.
    route_kind=("straight","left_curve","right_curve","straight")[seed%4] if not closed else "straight"
    curvature={"straight":0.,"left_curve":-.032,"right_curve":.032}[route_kind]
    curve_start=-3.5
    def route_point(x,y,z,fade=True):
        if not curvature or y>=curve_start:return Vector((x,y,z))
        t=y-curve_start;theta=curvature*t
        cx=(1-math.cos(theta))/curvature
        cy=curve_start+math.sin(theta)/curvature
        q=Vector((cx+x*math.cos(theta),cy-x*math.sin(theta),z))
        if not fade:return q
        # Road edges stay fixed; deformation fades outside the excavation.
        inner=width/2+.85
        w=max(0.,min(1.,(4.5-abs(x))/(4.5-inner)))
        w=w*w*(3-2*w)
        return Vector((x,y,z)).lerp(q,w)
    reference_group=None
    def tag(obj,label):
        obj["semantic_id"]=label;obj.data.materials.append(mats[label])
        if reference_group is not None and label in (1,2,3,18):
            obj["reference_group"]=reference_group
        return obj
    def box(label,loc,size):
        if curvature and label in (7,8) and size[1]>1.5 and loc[1]-size[1]/2<curve_start:
            # Segmented bedding/backfill volume follows the curved route.
            x,y,z=loc;wx,ly,h=size;n=max(2,math.ceil(ly/.15))
            verts=[];faces=[]
            for i in range(n+1):
                yy=y-ly/2+ly*i/n
                verts.extend([(x-wx/2,yy,z-h/2),(x+wx/2,yy,z-h/2),
                              (x+wx/2,yy,z+h/2),(x-wx/2,yy,z+h/2)])
            for i in range(n):
                for k in range(4):
                    j=(k+1)%4;faces.append((4*i+k,4*(i+1)+k,4*(i+1)+j,4*i+j))
            faces.extend([(3,2,1,0),tuple(4*n+k for k in range(4))])
            return mesh(label,"segmented_bedding",verts,faces)
        # Construct local coordinates directly. Hundreds of boxes per site
        # otherwise force a dependency graph evaluation for each operator.
        hx,hy,hz=(value*.5 for value in size)
        verts=[(x,y,z) for z in (-hz,hz) for x,y in
               ((-hx,-hy),(hx,-hy),(hx,hy),(-hx,hy))]
        faces=[(3,2,1,0),(4,5,6,7),(0,1,5,4),(1,2,6,5),(2,3,7,6),(3,0,4,7)]
        ob=mesh(label,"box",verts,faces)
        ob.location=loc
        return ob
    def tube(label,a,b,radius):
        a,b=Vector(a),Vector(b);d=b-a
        if curvature and label in (12,13,14,15,16,17) and d.length>1.5 and min(a.y,b.y)<curve_start:
            # Cross-sections are sampled before bending; their radius is never rescaled.
            n=max(2,math.ceil(d.length/.12));segments=32
            axis=d.normalized();u=axis.cross(Vector((0,0,1)))
            if u.length<1e-6:u=axis.cross(Vector((1,0,0)))
            u.normalize();v=axis.cross(u).normalized()
            verts=[];faces=[]
            for i in range(n+1):
                p=a.lerp(b,i/n)
                for k in range(segments):
                    ang=2*math.pi*k/segments
                    verts.append(tuple(p+radius*(math.cos(ang)*u+math.sin(ang)*v)))
            for i in range(n):
                for k in range(segments):
                    j=(k+1)%segments
                    faces.append((i*segments+k,(i+1)*segments+k,(i+1)*segments+j,i*segments+j))
            faces.extend([tuple(reversed(range(segments))),tuple(n*segments+k for k in range(segments))])
            obj=mesh(label,"segmented_utility",verts,faces)
            for poly in obj.data.polygons:poly.use_smooth=len(poly.vertices)==4
            # One longitudinal coloured sector on each of four quadrants.
            return utility_skin(obj,label,(i*segments+k for i in range(n) for k in range(segments) if k%8==1))
        bpy.ops.mesh.primitive_cylinder_add(vertices=24,radius=radius,depth=d.length,location=(a+b)/2)
        ob=bpy.context.object;ob.rotation_euler=d.to_track_quat("Z","Y").to_euler()
        for face in ob.data.polygons:
            if len(face.vertices)==4:face.use_smooth=True
        tag(ob,label)
        # Cylinder mesh is in its own local frame before the route mapping.
        # Side quads only; no stripes on end caps.
        stripe_faces=[p.index for p in ob.data.polygons if len(p.vertices)==4 and
                      abs((math.atan2(p.normal.y,p.normal.x)-math.pi/24+math.pi/4)%(math.pi/2)-math.pi/4)<math.pi/24+1e-6]
        return utility_skin(ob,label,stripe_faces)
    def mesh(label,name,verts,faces):
        data=bpy.data.meshes.new(name)
        data.from_pydata(verts,[],faces);data.update()
        obj=bpy.data.objects.new(name,data)
        bpy.context.collection.objects.link(obj)
        return tag(obj,label)
    def strip(label,name,edge_a,edge_b,reverse=False):
        verts=[p for pair in zip(edge_a,edge_b) for p in pair]
        faces=[(2*i,2*i+1,2*i+3,2*i+2) for i in range(len(edge_a)-1)]
        if reverse:faces=[tuple(reversed(f)) for f in faces]
        return mesh(label,name,verts,faces)
    # Batch small irregular angular aggregate into a single mesh per material.
    def aggregate(label,name,stones):
        verts=[];faces=[]
        for x,y,z,rx,ry,rz in stones:
            a=len(verts)
            for k in range(6):
                angle=math.pi*k/3
                r=detail.uniform(.76,1.17)
                verts.append((x+rx*r*math.cos(angle),y+ry*r*math.sin(angle),z+detail.uniform(-.18,.18)*rz))
            verts.extend([(x+detail.uniform(-.3,.3)*rx,y,z+rz),(x,y,z-rz*.55)])
            for k in range(6):
                n=(k+1)%6
                faces.extend([(a+k,a+n,a+6),(a+n,a+k,a+7)])
        return mesh(label,name,verts,faces)
    width=rng.uniform(.65,1.4);depth=rng.uniform(.75,1.45)
    context=("residential","rural_road","open_field","industrial","narrow_street")[(seed//10000+seed%5)%5]
    context_detail={"kind":context,"curbs":0,"sidewalks":0,"industrial_halls":0,
                    "field_rows":0,"roadside_posts":0,"fixed_fence_posts":0,
                    "fence_styles":[],"fence_infill_panels":0,"fence_infill_parts":0}
    rural=context in ("rural_road","open_field")
    road_half=4.25 if context=="narrow_street" else 4.7 if context=="rural_road" else 7.
    utilities=[]
    fill_top=None
    junction=None
    crossings=[]
    junction_rng=random.Random(seed+625019)
    soil_rng=random.Random(seed+773093)
    earth_detail={"wall_style":"closed","wall_relief_max_m":0.,"wall_faces":0,"slump_meshes":0,"slump_volume_m3":0.,
                  "wall_geometry_version":2,"fine_soil_faces":0,"max_soil_grid_step_m":0.}
    branch_sign=(1 if seed%2 else -1) if not closed and not partial and seed%3!=1 else 0
    branch_i0,branch_i1=110,116
    branch_end=3.65
    surface=rng.choice([4,5,6,8])
    street_layout=("asphalt_residential","paved_residential","mixed_roadworks")[seed%3]
    road_label=8 if context=="open_field" else 4 if context in ("rural_road","industrial") else 5 if street_layout=="paved_residential" else 4
    if closed:box(road_label,(0,0,-.25),(2*road_half,24,.5))
    else:
        ys=[-12+i*.15 for i in range(161)]
        sides={}
        earth_style=("compact_cohesive","mixed_soil","friable_gravel")[soil_rng.randrange(3)]
        relief={"compact_cohesive":.045,"mixed_soil":.085,"friable_gravel":.12}[earth_style]
        earth_detail["wall_style"]=earth_style
        # Site-stable local washouts. Recess away from the nominal utility envelope.
        pockets={sign:[(soil_rng.uniform(-10.5,10.5),soil_rng.uniform(.28,.90),soil_rng.uniform(.045,relief+.04)) for _ in range(6)]
                 for sign in (-1,1)}
        def recess(sign,y,t):
            # Zero at the floor; upper wall can be scalloped, but preserve branch joins.
            if sign==branch_sign and ys[branch_i0]-.3<=y<=ys[branch_i1]+.3:return 0.
            wav=.5+.24*math.sin(y*12.7+t*16.1+sign)+.20*math.cos(y*7.9-t*21.4)
            local=max((amp*math.exp(-((y-center)/span)**2) for center,span,amp in pockets[sign]),default=0.)
            return max(0.,min(.19,(relief*wav+local)*math.sin(math.pi*t/2)**1.4))
        def shift_edge(points,sign,t):
            return [(x+sign*recess(sign,y,t),y,z) for x,y,z in points]
        for sign in (-1,1):
            ground=road_label if context!="residential" or street_layout!="mixed_roadworks" else (surface if sign==-1 or rng.random()<.5 else rng.choice([4,5,6,8]))
            top=[(sign*(width/2+detail.uniform(-.018,.027)+.018*math.sin(y*1.7)),y,detail.uniform(-.009,.009)) for y in ys]
            # Keep the trench bottom wide enough for all planned utilities.
            bottom=[(sign*(width/2+rng.uniform(-.025,.035)),y,-depth) for y in ys]
            middle=[((a[0]+b[0])/2+sign*detail.uniform(-.055,.065),a[1],
                     (a[2]+b[2])/2+detail.uniform(-.045,.045)) for a,b in zip(top,bottom)]
            outside=[(sign*road_half,y,0.) for y in ys]
            # Shift shared vertices once, so cut, wall and ground meet without cracks.
            top=shift_edge(top,sign,1.)
            middle=shift_edge(middle,sign,.5)
            lip=[(x+sign*rng.uniform(.035,.075),y,z) for x,y,z in top]
            has_branch=sign==branch_sign
            def interrupted_strip(label,name,low,high):
                if not has_branch:return [strip(label,name,low,high,reverse=sign<0)]
                return [strip(label,name+"_before",low[:branch_i0+1],high[:branch_i0+1],reverse=sign<0),
                        strip(label,name+"_after",low[branch_i1:],high[branch_i1:],reverse=sign<0)]
            interrupted_strip(ground,"ground",lip,outside)
            # A cut in asphalt or pavers exposes the same surface on its lip.
            # A class-colored stripe would leak the training label into RGB.
            def cut_material(obj):
                obj.data.materials.clear()
                obj.data.materials.append(mats[ground])
            for edge in interrupted_strip(11,"cut_edge",top,lip):cut_material(edge)
            # Exposed pavement/sub-base/soil layers are all trench-wall semantics.
            def blend(low,high,t):
                return [tuple((1-t)*a+t*b for a,b in zip(p,q)) for p,q in zip(low,high)]
            # Thicknesses in metres, not proportional to excavation depth.
            # Sample edge elevations from the wall so material boundaries remain joined.
            pavement_thickness=detail.uniform(.08,.15)
            base_thickness=detail.uniform(.13,.25)
            # Vary strata thickness along the cut, while retaining monotonic boundaries.
            def varied_boundary(thickness,amplitude,phase):
                points=[]
                for lo,hi in zip(middle,top):
                    y=lo[1]
                    fluct=amplitude*(.65*math.sin(y*2.7+phase)+.35*math.cos(y*6.2))
                    t=max(.03,min(.96,1-(thickness+fluct)/(hi[2]-lo[2])))
                    points.append(tuple((1-t)*a+t*b for a,b in zip(lo,hi)))
                return points
            asphalt_base=varied_boundary(pavement_thickness,.018,sign)
            gravel_base=varied_boundary(pavement_thickness+base_thickness,.045,sign+1.3)
            # Triangulated relief within each band. Shared top/bottom edges unchanged.
            # Displace only outwards, never into the installed pipe/cable envelope.
            def band(name,low,high,material):
                segments=[(0,len(ys)-1)] if not has_branch else [(0,branch_i0),(branch_i1,len(ys)-1)]
                for first,last in segments:
                    vs=[];fs=[]
                    # Subdivide only the two soil bands. Keep the pavement
                    # and subbase boundaries on their original straight
                    # segments, including the endpoints at side excavations.
                    fine_soil=material in (8,10) and name in ("upper_soil","lower_soil")
                    subdivisions=3 if fine_soil else 1
                    levels=8 if fine_soil else 4
                    columns=(last-first)*subdivisions+1
                    for column in range(columns):
                        j=min(last-1,first+column//subdivisions)
                        fraction=column/subdivisions-(j-first)
                        a=tuple(u+(v-u)*fraction for u,v in zip(low[j],low[j+1]))
                        b=tuple(u+(v-u)*fraction for u,v in zip(high[j],high[j+1]))
                        for k in range(levels+1):
                            t=k/levels
                            x,y,z=((1-t)*u+t*v for u,v in zip(a,b))
                            edgefade=min(1.,column/(2*subdivisions),(columns-1-column)/(2*subdivisions))
                            if fine_soil:
                                # Multiple non-commensurate spatial scales
                                # make irregular clods and vertical gouges,
                                # instead of a repeating sawtooth surface.
                                phase=seed*.017+sign*.71
                                shape=.46+.20*math.sin(y*17.3+z*13.7+phase)
                                shape+=.17*math.sin(y*41.9-z*26.1+phase*.7)
                                shape+=.15*math.cos(y*7.1+z*54.3-phase)
                            else:
                                shape=.52+.24*math.sin(y*19+z*28)+.23*math.cos(y*11-z*19)
                            extra=relief*.46*math.sin(math.pi*t)*edgefade*max(0.,min(1.,shape))
                            if k in (0,levels) or column in (0,columns-1):extra=0.
                            assert 0.<=extra<=relief*.46+1e-9
                            earth_detail["wall_relief_max_m"]=max(earth_detail["wall_relief_max_m"],extra)
                            vs.append((x+sign*extra,y,z))
                    stride=levels+1
                    for j in range(columns-1):
                        for k in range(levels):
                            a=j*stride+k;b=a+stride
                            faces=[(a,b,b+1),(a,b+1,a+1)] if (j+k)%2 else [(a,b,a+1),(b,b+1,a+1)]
                            if sign<0:faces=[tuple(reversed(f)) for f in faces]
                            fs.extend(faces)
                    assert len(fs)==2*(columns-1)*levels
                    if fine_soil:
                        earth_detail["fine_soil_faces"]+=len(fs)
                        earth_detail["max_soil_grid_step_m"]=max(earth_detail["max_soil_grid_step_m"],.15/subdivisions)
                    obj=mesh(10,name+"_rough",vs,fs)
                    obj.data.materials.clear();obj.data.materials.append(mats[material])
                    earth_detail["wall_faces"]+=len(fs)
            band("pavement_cut",asphalt_base,top,ground)
            band("granular_subbase",gravel_base,asphalt_base,6)
            band("upper_soil",middle,gravel_base,8)
            band("lower_soil",bottom,middle,10)
            if has_branch:
                i0,i1=branch_i0,branch_i1
                y0,y1=ys[i0],ys[i1]
                # Actual opening in the main wall and surface, not a painted line.
                # Connect side-wall endpoints to a closed rectangular branch end.
                def end_point(p):return (sign*branch_end,p[1],p[2])
                for i in (i0,i1):
                    for low,high,material in ((bottom,middle,10),(middle,gravel_base,8),
                                               (gravel_base,asphalt_base,6),(asphalt_base,top,ground)):
                        obj=mesh(10,"branch_layer", [low[i],end_point(low[i]),end_point(high[i]),high[i]],[(0,1,2,3)])
                        obj.data.materials.clear();obj.data.materials.append(mats[material])
                    outside_lip=(sign*branch_end,ys[i],0.)
                    cut_material(mesh(11,"branch_cut_edge",[top[i],outside_lip,
                         (sign*branch_end,ys[i]+(-.05 if i==i0 else .05),0.),lip[i]],[(0,1,2,3)]))
                mesh(9,"branch_floor",[bottom[i0],end_point(bottom[i0]),end_point(bottom[i1]),bottom[i1]],[(0,1,2,3)])
                mesh(10,"branch_end_wall",[(sign*branch_end,y0,-depth),(sign*branch_end,y1,-depth),
                    (sign*branch_end,y1,0),(sign*branch_end,y0,0)],[(0,1,2,3)])
                # Preserve the road beyond the excavated branch.
                mesh(ground,"ground_beyond_branch",[(sign*branch_end,y0,0),outside[i0],
                    outside[i1],(sign*branch_end,y1,0)],[(0,1,2,3)])
                junction={"kind":"side_excavation","side":"right" if sign>0 else "left",
                    "width_m":y1-y0,"depth_m":depth,"start_y_m":y0,"end_y_m":y1,
                    "outer_end_x_m":sign*branch_end,"connection_to_main":True}
            # Tiny embedded stones and fragmented cut edge, not artificial large boulders.
            stones=[]
            for j in range(280):
                idx=detail.randrange(2,len(ys)-2)
                if has_branch and branch_i0<=idx<=branch_i1:continue
                t=detail.uniform(.12,.77)
                # Select the actual band containing the stone's height.
                edges=(bottom[idx],middle[idx],gravel_base[idx],asphalt_base[idx],top[idx])
                z=-depth+t*(top[idx][2]+depth)
                lo,hi=next(((a,b) for a,b in zip(edges,edges[1:]) if a[2]<=z<=b[2]),(edges[0],edges[1]))
                f=(z-lo[2])/max(1e-6,hi[2]-lo[2])
                x=lo[0]*(1-f)+hi[0]*f-sign*.012
                r=detail.uniform(.008,.028)
                stones.append((x,ys[idx],z,r*.7,r*1.4,r))
            aggregate(10,"embedded_wall_aggregate",stones)
            chips=[]
            for j in range(130):
                idx=detail.randrange(1,len(ys)-1)
                if has_branch and branch_i0<=idx<=branch_i1:continue
                x,y,z=top[idx];r=detail.uniform(.006,.026)
                chips.append((x+sign*detail.uniform(.012,.065),y,z,r,r*1.2,r*.45))
            aggregate(11,"cut_edge_fragments",chips)
            sides[sign]=bottom
        assert earth_detail["fine_soil_faces"]>0
        assert earth_detail["max_soil_grid_step_m"]<=.05+1e-9
        strip(9,"trench_floor",sides[-1],sides[1])
        # Small wall-side slumps limited to the naturally exposed floor before
        # installed utilities begin at y=-6. No fabricated pipe intersections.
        for sign in (-1,1):
            for _ in range(3):
                y=soil_rng.uniform(-10.9,-7.2)
                ix=min(len(ys)-1,max(0,round((y+12)/.15)))
                wall=sides[sign][ix][0]
                reach=min(width*.20,soil_rng.uniform(.07,.16));span=soil_rng.uniform(.18,.50)
                height=soil_rng.uniform(.055,.16)
                vs=[];fs=[];n=12
                for j in range(n+1):
                    t=j/n;yy=y-span+2*span*t
                    fade=math.sin(math.pi*t)**.75
                    for q in range(4):
                        u=q/3
                        x=wall-sign*reach*fade*u
                        z=-depth+height*fade*(1-u)**1.4
                        vs.append((x,yy,z))
                for j in range(n):
                    for q in range(3):
                        a=j*4+q
                        fs.extend([(a,a+4,a+5),(a,a+5,a+1)])
                mesh(9,"small_wall_slump",vs,fs)
                earth_detail["slump_meshes"]+=1
                earth_detail["slump_volume_m3"]+=height*reach*span/2
        # Loose earth and angular aggregate at physically plausible scales.
        floorstones=[]
        for j in range(330):
            y=detail.uniform(-11,11);x=detail.uniform(-width*.45,width*.45)
            r=detail.uniform(.008,.038)
            floorstones.append((x,y,-depth+r*.15,r*1.3,r,r*.75))
        aggregate(9,"loose_floor_stones",floorstones)
        soil=[]
        for j in range(480):
            y=detail.uniform(-10,10)
            x=detail.choice([-1,1])*detail.uniform(width/2+.09,width/2+.70)
            if branch_sign*x>0 and ys[branch_i0]-.08<y<ys[branch_i1]+.08:continue
            r=detail.uniform(.009,.058)
            soil.append((x,y,r*.2,r*1.4,r,r*.65))
        aggregate(8,"scattered_excavated_soil",soil)
        # Bedding with exposed natural floor before the installed section.
        bedding=trench.uniform(.07,.12)
        box(7,(0,2.0,-depth+bedding/2),(width+.08,16,bedding))
        count=trench.randint(1,3)
        lane_width=width/count
        def profile_y(label,x,y,z,profile,segments=32):
            # profile: (axial offset metres, radius metres).
            verts=[];faces=[]
            for offset,rr in profile:
                for k in range(segments):
                    ang=2*math.pi*k/segments
                    verts.append((x+rr*math.cos(ang),y+offset,z+rr*math.sin(ang)))
            for i in range(len(profile)-1):
                for k in range(segments):
                    n=(k+1)%segments
                    faces.append((i*segments+k,(i+1)*segments+k,(i+1)*segments+n,i*segments+n))
            faces.extend([tuple(reversed(range(segments))),
                          tuple((len(profile)-1)*segments+k for k in range(segments))])
            obj=mesh(label,"dimensional_profile",verts,faces)
            for poly in obj.data.polygons:poly.use_smooth=len(poly.vertices)==4
            utility_skin(obj,label)
            # End transition bands are material assignments within the existing envelope.
            if label==16 and len(profile)>3:
                obj.data.materials.append(seam_finish)
                for k in range(segments):
                    for ring in (0,len(profile)-2):
                        obj.data.polygons[ring*segments+k].material_index=1
                        utility_detail["profile_band_faces"]+=1
            return obj
        def joint_profile(kind,l,r,rr,style):
            # Unspecified body details are illustrative, never altered catalogue
            # lengths or diameters. Dedicated RNG prevents changes to site layout.
            if not 0<r<rr or l<=0:raise ValueError("Invalid joint envelope")
            if kind=="MV_Schrumpfmuffe":
                shoulder=style.uniform(.25,.33);transition=style.uniform(.37,.45)
                normalized=[(-.5,r),(-transition,r),(-shoulder,rr),(shoulder,rr),(transition,r),(.5,r)]
                variant="long_taper" if shoulder<.29 else "short_taper"
            elif kind=="Giessharz-Verbindungsmuffe":
                shoulder=style.uniform(.30,.43);neck=style.uniform(.44,.48)
                normalized=[(-.5,r),(-neck,r),(-shoulder,rr),(shoulder,rr),(neck,r),(.5,r)]
                variant="rounded_box" if style.random()<.5 else "oval_shell"
            elif kind=="Elektroschweissmuffe":
                # Raised end collars and moulded bands remain within known OD.
                variant=style.choice(("plain_sleeve","collared_sleeve","banded_sleeve","recessed_terminals"))
                q=rr-(rr-r)*.18
                if variant=="plain_sleeve":normalized=[(-.5,rr),(-.44,rr),(.44,rr),(.5,rr)]
                elif variant=="collared_sleeve":normalized=[(-.5,rr),(-.42,rr),(-.38,q),(.38,q),(.42,rr),(.5,rr)]
                elif variant=="recessed_terminals":
                    recess=r+(rr-r)*.30
                    normalized=[(-.5,rr),(-.40,rr),(-.34,recess),(.34,recess),(.40,rr),(.5,rr)]
                else:normalized=[(-.5,rr),(-.40,rr),(-.36,q),(-.20,q),(-.16,rr),(.16,rr),(.20,q),(.36,q),(.40,rr),(.5,rr)]
            else:raise ValueError(kind)
            profile=[(offset*l,radius) for offset,radius in normalized]
            assert profile[0][0]==-l/2 and profile[-1][0]==l/2
            assert max(rad for _,rad in profile)==rr
            assert all(a[0]<b[0] for a,b in zip(profile,profile[1:]))
            assert all(r<=rad<=rr for _,rad in profile)
            return profile,variant
        def hollow_conduit(x,z,begin,end,outer,inner):
            # Two concentric cylindrical surfaces and annular end faces.
            # No disk closes the opening; camera rays can hit the actual contents.
            if not 0<inner<outer or end<=begin:raise ValueError("Invalid conduit dimensions")
            n=64;verts=[];faces=[]
            steps=max(1,math.ceil((end-begin)/.15)) if curvature else 1
            for rr in (outer,inner):
                for i in range(steps+1):
                    y=begin+(end-begin)*i/steps
                    for k in range(n):
                        a=2*math.pi*k/n
                        verts.append((x+rr*math.cos(a),y,z+rr*math.sin(a)))
            ring_count=(steps+1)*n
            for i in range(steps):
                for k in range(n):
                    b=(k+1)%n;a=i*n
                    faces.extend([(a+k,a+b,a+n+b,a+n+k),
                                  (ring_count+a+k,ring_count+a+n+k,ring_count+a+n+b,ring_count+a+b)])
            for k in range(n):
                b=(k+1)%n;a=steps*n
                faces.extend([(k,ring_count+k,ring_count+b,b),
                              (a+k,a+b,ring_count+a+b,ring_count+a+k)])
            obj=mesh(13,"hollow_Kabelschutzrohr",verts,[face[::-1] for face in faces])
            for i,face in enumerate(obj.data.polygons):face.use_smooth=i<steps*n*2
            for i,v in enumerate(obj.data.vertices):
                expected=outer if i<ring_count else inner
                if abs(math.hypot(v.co.x-x,v.co.z-z)-expected)>1e-6:
                    raise RuntimeError("Conduit mesh diameter mismatch")
            return utility_skin(obj,13)
        def mark_fitting(obj,kind):
            obj["fitting_kind"]=kind
            obj["fitting_instance_id"]=obj.name
            obj["fitting_family_id"]=FITTING_FAMILIES[FITTING_FAMILY_BY_KIND[kind]]
            if kind in ("Schieber","Anbohrbruecke","Flanschverbindung"):
                obj.data.materials.clear();obj.data.materials.append(cast_finish)
            elif kind.startswith("Bogen_") or kind in ("T_Stueck_90","Reduktion","Endkappe"):
                obj.data.materials.clear();obj.data.materials.append(joint_finish)
            # Keep joint transition-band material on cable/electrofusion profiles.
            utility_detail["fitting_surface_variants"]+=1
            return obj
        def fitting_component(obj,primary):
            # Preserve the component material; label the visible assembly, not
            # just its principal mesh. Keep independent fittings distinct.
            obj["fitting_family_id"]=primary["fitting_family_id"]
            obj["fitting_instance_id"]=primary["fitting_instance_id"]
            return obj
        def hex_head_z(label,x,y,z0,z1,radius,primary,phase=0.):
            """Illustrative hex fastener inside the parent fitting envelope."""
            assert radius>0 and z1>z0
            verts=[(x+radius*math.cos(phase+k*math.tau/6),
                    y+radius*math.sin(phase+k*math.tau/6),z)
                   for z in (z0,z1) for k in range(6)]
            faces=[tuple(reversed(range(6))),tuple(range(6,12))]
            faces.extend((k,(k+1)%6,(k+1)%6+6,k+6) for k in range(6))
            head=mesh(label,"fitting_hex_head",verts,faces)
            head.data.materials[0]=seam_finish
            for face in head.data.polygons:face.use_smooth=False
            return fitting_component(head,primary)
        choices=uc.compatible_options(lane_width)
        for j in range(count):
            label=trench.choice(sorted({p["class_id"] for p in choices}))
            product=trench.choice([p for p in choices if p["class_id"]==label])
            d=product["outer_mm"];r=d/2000
            x=-width/2+(j+.5)*lane_width
            forced_form=None
            if target_form is not None and not target_placed and (count==1 or j in (0,count-1)):
                # Choose a compatible catalogue pipe, never resize a fitting.
                available=[]
                for candidate in choices:
                    if candidate["class_id"] not in (14,15):continue
                    cd=candidate["outer_mm"]
                    if target_form=="Reduktion" and any(a==cd for a,b in uc.REDUCER):
                        available.append(candidate)
                    elif target_form=="T_Stueck" and width/2-abs(x)>uc.TEE[cd][1]/1000+.02:
                        available.append(candidate)
                    elif (target_form=="Anbohrbruecke" and candidate["class_id"]==14 and cd in uc.SADDLES
                          and uc.SADDLES[cd][3]<=lane_width*900
                          and -depth+bedding+cd/2000+.015+uc.SADDLES[cd][4]/1000<-.02):
                        available.append(candidate)
                if available:
                    product=trench.choice(available);label=product["class_id"]
                    d=product["outer_mm"];r=d/2000
                    forced_form={"Reduktion":"reducer","T_Stueck":"tee","Anbohrbruecke":"saddle"}[target_form]
            if label==13:
                inner_mm=d-2*product["wall_mm"]
                inner=inner_mm/2000
                z=-depth+bedding+r
                begin,end=-6.,10.
                shell=hollow_conduit(x,z,begin,end,r,inner)
                # Opaque tube walls; filled or empty ducts. MV phases form a
                # centroid-centred trefoil inside the circular bore.
                compatible=[]
                for cable in uc.CATALOG:
                    if cable["class_id"]!=12:continue
                    cable_radius=cable["outer_mm"]/2000
                    reach=cable_radius if cable["cores"]==4 else cable_radius*(1+2/math.sqrt(3))
                    if reach+.003<=inner:compatible.append(cable)
                contents=[]
                state=trench.choice(["empty","inserted","exposed_end"]) if compatible else "empty"
                if state!="empty":
                    cable=trench.choice(compatible);cable_radius=cable["outer_mm"]/2000
                    if cable["cores"]==4:offsets=[(0,0)]
                    else:offsets=[(-cable_radius,-cable_radius/math.sqrt(3)),(cable_radius,-cable_radius/math.sqrt(3)),(0,2*cable_radius/math.sqrt(3))]
                    start=begin-.75 if state=="exposed_end" else begin+.04
                    finish_y=end-.04
                    for phase,(dx,dz) in enumerate(offsets,1):
                        if math.hypot(dx,dz)+cable_radius+.003>inner+1e-9:
                            raise RuntimeError("Cable does not fit conduit bore")
                        tube(12,(x+dx,start,z+dz),(x+dx,finish_y,z+dz),cable_radius)
                        contents.append({**cable,"phase":phase,"offset_x_m":dx,
                            "offset_z_m":dz,"start_y_m":start,"end_y_m":finish_y})
                utilities.append({**product,"diameter_m":d/1000,"inner_mm":inner_mm,
                    "center_x_m":x,"center_z_m":z,"max_outer_mm":d,
                    "assembly_top_m":z+r,"formation":"single","fittings":[],
                    "duct_state":state,"duct_start_y_m":begin,"duct_end_y_m":end,
                    "contained_cables":contents})
                continue
            if label==12 and product["cores"]==1:
                # A three-phase single-core circuit. Use actual OD for each phase.
                # Flat touching, flat spaced one OD, or touching trefoil.
                # Stagger the three joints longitudinally so that joint bodies
                # never intersect one another or the neighbouring cable.
                joint_options=uc.compatible_mv_joints(product)
                joint=trench.choice(joint_options) if joint_options else None
                if joint and trench.random()<.55:
                    jr=joint["outer_mm"]/2000
                    pitch=max(4*r,jr+r+.004)
                    envelope=2*(pitch+jr)
                    if envelope<=lane_width*.90:
                        z=-depth+bedding+jr
                        l=joint["length_mm"]/1000
                        phases=[];fittings=[]
                        for phase,dx in enumerate((-pitch,0,pitch),1):
                            xx=x+dx;yy=-2+(phase-1)*(l+.25)
                            tube(12,(xx,-6,z),(xx,10,z),r)
                            profile,variant=joint_profile("MV_Schrumpfmuffe",l,r,jr,random.Random(f"mv_joint:{seed}:{j}:{phase}"))
                            mark_fitting(profile_y(16,xx,yy,z,profile),"MV_Schrumpfmuffe")
                            phases.append({"phase":phase,"center_x_m":xx,"center_z_m":z,"outer_mm":d})
                            fittings.append({**joint,"phase":phase,"center_y_m":yy,
                                "center_x_m":xx,"center_z_m":z,"illustrative_shape_variant":variant})
                        utilities.append({**product,"diameter_m":d/1000,
                            "center_x_m":x,"center_z_m":z,"max_outer_mm":envelope*1000,
                            "assembly_top_m":z+jr,"formation":"flat_staggered_joints",
                            "phases":phases,"fittings":fittings})
                        continue
                formations=["trefoil"] if 2*d/1000<=lane_width*.90 else []
                if 3*d/1000<=lane_width*.90:formations.append("flat_touching")
                if 5*d/1000<=lane_width*.90:formations.append("flat_spaced")
                if not formations:
                    # Reject an oversized product for this lane rather than scale it.
                    product=trench.choice([p for p in choices if p["class_id"]==12 and p["cores"]==4])
                    d=product["outer_mm"];r=d/2000
                else:
                    formation=trench.choice(formations)
                    if formation=="trefoil":
                        offsets=[(-r,0),(r,0),(0,math.sqrt(3)*r)]
                    else:
                        pitch=2*r if formation=="flat_touching" else 4*r
                        offsets=[(-pitch,0),(0,0),(pitch,0)]
                    z=-depth+bedding+r
                    phases=[]
                    for phase,(dx,dz) in enumerate(offsets,1):
                        tube(12,(x+dx,-6,z+dz),(x+dx,10,z+dz),r)
                        phases.append({"phase":phase,"center_x_m":x+dx,"center_z_m":z+dz,
                                       "outer_mm":d})
                    envelope_width=2*(max(abs(dx) for dx,dz in offsets)+r)
                    top=z+max(dz for dx,dz in offsets)+r
                    utilities.append({**product,"diameter_m":d/1000,
                        "center_x_m":x,"center_z_m":z,"max_outer_mm":envelope_width*1000,
                        "assembly_top_m":top,"formation":formation,"phases":phases,"fittings":[]})
                    continue
            # Additional fittings only in open trenches. Their catalog dimensions
            # are explicit; unspecified casting surfaces are approximate.
            if label in (14,15) and not partial and forced_form in (None,"saddle"):
                medium=product["medium"]
                options=[]
                if d in uc.VALVES[medium] and d*2.15<=lane_width*900 and depth>bedding+d*2.15/2000+uc.VALVES[medium][d][3]/1000+.03:options.append("valve")
                if label==14 and d in uc.SADDLES and uc.SADDLES[d][3]<=lane_width*900:options.append("saddle")
                if label==14 and d in uc.FLANGES and uc.FLANGES[d][1]<=lane_width*900:options.append("flange")
                if forced_form=="saddle" or (options and trench.random()<.48):
                    if forced_form=="saddle":
                        assert "saddle" in options
                        kind="saddle"
                        target_placed=True
                    else:
                        kind=trench.choice(options)
                    y=trench.uniform(-1.5,1.5)
                    fittings=[]
                    if kind=="valve":
                        article,length,end,height,spindle=uc.VALVES[medium][d]
                        l=length/1000;w=d*2.15/1000;body=l-2*end/1000
                        z=-depth+bedding+w/2
                        tube(label,(x,-6,z),(x,y-l/2,z),r)
                        tube(label,(x,y+l/2,z),(x,10,z),r)
                        tube(label,(x,y-l/2,z),(x,y+l/2,z),r)
                        # Rounded casting with short shoulders at the PE weld ends.
                        # Vary undocumented casting features independently of nominal
                        # diameter. The same installed part survives repeat visits.
                        style=random.Random(f"valve:{seed}:{j}")
                        shoulder=style.uniform(.24,.38)
                        barrel=style.uniform(.09,.20)
                        bolts=style.choice((4,6,8))
                        flange_level=style.uniform(.39,.50)
                        neck_fraction=style.uniform(.09,.18)
                        # Illustrative silhouettes, not separate verified manufacturer CAD.
                        variant=style.choice(("rounded","stepped_shoulders","broad_barrel"))
                        if variant=="stepped_shoulders":
                            casting=[(-body/2,r),(-body*.46,r*1.06),(-body*.40,r*1.06),
                                     (-body*.34,w*.48),(-body*.30,w*.48),(-body*barrel,w/2),
                                     (body*barrel,w/2),(body*.30,w*.48),(body*.34,w*.48),
                                     (body*.40,r*1.06),(body*.46,r*1.06),(body/2,r)]
                        elif variant=="broad_barrel":
                            casting=[(-body/2,r),(-body*.45,r*1.03),(-body*.38,w*.48),
                                     (-body*.30,w/2),(body*.30,w/2),(body*.38,w*.48),
                                     (body*.45,r*1.03),(body/2,r)]
                        else:
                            casting=[(-body/2,r),(-body*.45,r*1.03),(-body*shoulder,w*.49),
                                     (-body*barrel,w/2),(body*barrel,w/2),(body*shoulder,w*.49),
                                     (body*.45,r*1.03),(body/2,r)]
                        assert all(a[0]<b[0] for a,b in zip(casting,casting[1:]))
                        assert casting[0]==(-body/2,r) and casting[-1]==(body/2,r)
                        assert max(rad for _,rad in casting)==w/2
                        assert all(r<=rad<=w/2 for _,rad in casting)
                        housing=mark_fitting(profile_y(label,x,y,z,casting),"Schieber")
                        enamel=cast_finish.copy();enamel.name="coated_valve_casting"
                        shader=enamel.node_tree.nodes.get("Principled BSDF")
                        coating=shader.inputs["Base Color"].links[0].from_node.color_ramp
                        coating.elements[0].color=(.035,.20,.43,1) if medium=="water" else (.28,.22,.07,1)
                        shader.inputs["Metallic"].default_value=.06
                        shader.inputs["Coat Weight"].default_value=.32
                        shader.inputs["Coat Roughness"].default_value=.22
                        housing.data.materials[0]=enamel
                        # Catalogue H is interpreted as axis-to-spindle-top.
                        # The bonnet and cover proportions are illustrative.
                        top=z+height/1000;stem=spindle/1000
                        neck=top-stem
                        flange_z=z+w*flange_level
                        rings=[(z+w*.16,.37,.31),(flange_z,.45,.38),
                                (flange_z+w*.04,.45,.38),(flange_z+w*.06,.39,.33),
                                (flange_z+w*.09,.43,.36),(flange_z+w*.12,.43,.36),
                                (flange_z+w*.13,.30,.23)]
                        bonnet_start=rings[-1][0]
                        bonnet_height=neck-bonnet_start
                        assert bonnet_height>0
                        bonnet_variant=style.choice(("tapered","stepped","domed"))
                        if bonnet_variant=="stepped":
                            levels=[(.25,.30,.23),(.31,.22,.17),(.67,.22,.17),(.74,neck_fraction+.02,.12)]
                        elif bonnet_variant=="domed":
                            levels=[(.20,.32,.25),(.40,.29,.22),(.64,.23,.17),(.85,neck_fraction+.02,.12)]
                        else:
                            levels=[(.75,neck_fraction+.02,.12)]
                        rings.extend((bonnet_start+bonnet_height*t,rx,ry) for t,rx,ry in levels)
                        rings.append((neck,neck_fraction,.10))
                        assert all(a[0]<b[0] for a,b in zip(rings,rings[1:]))
                        assert all(0<rx<=.5 and 0<ry<=.5 for _,rx,ry in rings)
                        verts=[];faces=[];sides=32
                        for elevation,rx,ry in rings:
                            for k in range(sides):
                                angle=math.tau*k/sides
                                verts.append((x+w*rx*math.cos(angle),y+body*ry*math.sin(angle),elevation))
                        for level in range(len(rings)-1):
                            for k in range(sides):
                                a=level*sides+k;b=level*sides+(k+1)%sides
                                faces.append((a,b,b+sides,a+sides))
                        faces.append(tuple(range(len(verts)-sides,len(verts))))
                        bonnet=mesh(label,"valve_bonnet",verts,faces)
                        bonnet.data.materials[0]=enamel
                        fitting_component(bonnet,housing)
                        for face in bonnet.data.polygons:face.use_smooth=len(face.vertices)==4
                        for k in range(bolts):
                            angle=(k+.5)*math.tau/bolts
                            bx=x+w*.37*math.cos(angle);by=y+body*.30*math.sin(angle)
                            # Same original bolt envelope, faceted hex head
                            # instead of a featureless round cylinder.
                            hex_head_z(label,bx,by,flange_z+w*.116,
                                       flange_z+w*.151,w*.036,housing,phase=angle)
                            utility_detail["valve_hex_heads"]+=1
                        spindle_obj=box(label,(x,y,top-stem/2),(stem,stem,stem))
                        spindle_obj.data.materials[0]=cast_finish
                        fitting_component(spindle_obj,housing)
                        fittings.append(dict(kind="Schieber",illustrative_bolt_count=bolts,illustrative_hex_head_count=bolts,article=article,length_mm=length,weld_end_mm=end,
                            H_mm=height,spindle_mm=spindle,source=uc.VALVE_SOURCE[medium],
                            modeled_width_mm=w*1000,illustrative_shape_variant=variant,
                            illustrative_bonnet_variant=bonnet_variant,
                            shape_kind="nominal_envelope_approximation"))
                    elif kind=="saddle":
                        article,bore,length,wide,h1=uc.SADDLES[d]
                        w=wide/1000;l=length/1000
                        z=-depth+bedding+r+.015
                        tube(label,(x,-6,z),(x,10,z),r)
                        saddle=mark_fitting(tube(label,(x,y-l/2,z),(x,y+l/2,z),r+.012),"Anbohrbruecke")
                        saddle_style=random.Random(f"saddle:{seed}:{j}")
                        saddle_variant=saddle_style.choice(("continuous_clamp","split_clamp"))
                        wing=w/2-r-.012
                        assert wing>0
                        for sign in (-1,1):
                            xx=x+sign*(r+.012+wing/2)
                            if saddle_variant=="split_clamp":
                                for offset in (-.29,.29):
                                    fitting_component(box(label,(xx,y+offset*l,z),
                                        (wing,l*.42,.028)),saddle)
                            else:
                                fitting_component(box(label,(xx,y,z),(wing,l,.028)),saddle)
                        top=z+h1/1000
                        # Four clamp fastener heads remain inside the listed
                        # saddle length, width and outlet-height envelope.
                        # If a compact clamp has no room, omit the detail.
                        saddle_heads=0
                        head_radius=min(wing*.28,l*.065,.009)
                        head_base=z+.012
                        head_top=min(z+.026,top-.001)
                        if head_radius>=.002 and head_top>head_base:
                            for side in (-1,1):
                                bx=x+side*(r+.012+wing/2)
                                for offset in (-.29,.29):
                                    by=y+offset*l
                                    assert abs(bx-x)+head_radius<=w/2+1e-9
                                    assert abs(by-y)+head_radius<=l/2+1e-9
                                    hex_head_z(label,bx,by,head_base,head_top,
                                               head_radius,saddle,phase=side*.2)
                                    saddle_heads+=1
                            utility_detail["saddle_hex_heads"]+=saddle_heads
                        # Outlet housing diameter is an explicitly approximate
                        # envelope, not the catalogue bore used as outer diameter.
                        outlet=max(.026,bore/2000+.009)
                        outlet_variant=saddle_style.choice(("straight","stepped"))
                        if outlet_variant=="stepped":
                            mid=z+r+(top-z-r)*.65
                            fitting_component(tube(label,(x,y,z+r),(x,y,mid),outlet),saddle)
                            fitting_component(tube(label,(x,y,mid),(x,y,top),outlet*.77),saddle)
                        else:
                            fitting_component(tube(label,(x,y,z+r),(x,y,top),outlet),saddle)
                        fittings.append(dict(kind="Anbohrbruecke",article=article,bore_mm=bore,
                            length_mm=length,width_mm=wide,H1_mm=h1,source=uc.SADDLE_SOURCE,
                            illustrative_shape_variant=saddle_variant,illustrative_outlet_variant=outlet_variant,
                            illustrative_hex_head_count=saddle_heads,
                            shape_kind="nominal_envelope_approximation"))
                    else:
                        article,od,pcd,bore,hole,thick,n=uc.FLANGES[d]
                        w=od/1000;t=thick/1000
                        z=-depth+bedding+w/2
                        tube(label,(x,-6,z),(x,10,z),r)
                        # Assembled flange: bolt positions and outside envelope
                        # are catalogue based. Ring/adapter interior not resolved.
                        flange=None
                        for sign in (-1,1):
                            yy=y+sign*(t/2+.003)
                            ring=mark_fitting(tube(label,(x,yy-t/2,z),(x,yy+t/2,z),w/2),"Flanschverbindung")
                            if flange is None:flange=ring
                            else:fitting_component(ring,flange)
                        for k in range(n):
                            a=2*math.pi*(k+.5)/n
                            xx=x+pcd/2000*math.cos(a);zz=z+pcd/2000*math.sin(a)
                            fitting_component(tube(label,(xx,y-t-.012,zz),(xx,y+t+.012,zz),hole/2000*.88),flange)
                            # Distinct hexagonal heads/nuts, inside ring OD.
                            # Bolt-head dimensions are illustrative, not catalogue values.
                            hr=min(hole/2000*1.35,(od-pcd)/2000-.002)
                            assert hr>hole/2000*.88
                            for sign in (-1,1):
                                hy=y+sign*(t+.009)
                                head=profile_y(label,xx,hy,zz,[(-.004,hr),(.004,hr)],segments=6)
                                for face in head.data.polygons:face.use_smooth=False
                                head.data.materials[0]=seam_finish
                                fitting_component(head,flange)
                        top=z+w/2
                        fittings.append(dict(kind="Flanschverbindung",article=article,outer_mm=od,
                            bolt_circle_mm=pcd,bore_mm=bore,bolt_hole_mm=hole,thickness_mm=thick,
                            bolt_count=n,illustrative_hex_component_count=2*n,source=uc.FLANGE_SOURCE,
                            shape_kind="nominal_envelope_approximation"))
                    # If the fitting would rise above the ground, reject this
                    # geometry rather than silently scale it or accept invalid fill.
                    if top>=-.02:raise RuntimeError("Fitting exceeds trench clearance")
                    utilities.append({**product,"diameter_m":d/1000,"center_x_m":x,
                        "center_z_m":z,"max_outer_mm":w*1000,"assembly_top_m":top,
                        "formation":"single","fittings":fittings})
                    continue
            fitting=None
            if label in (14,15) and trench.random()<.65:
                od,length=uc.EF[d]
                if od*.001<=lane_width*.90:
                    fitting={"kind":"Elektroschweissmuffe","outer_mm":od,
                             "length_mm":length,"source":uc.EF_SOURCE}
            elif label==12 and product["voltage_kv"]==1 and 95<=product["section_mm2"]<=185 and trench.random()<.60:
                if uc.LV_JOINT["outer_mm"]*.001<=lane_width*.90:
                    fitting={"kind":"Giessharz-Verbindungsmuffe",**uc.LV_JOINT}
            envelope=max(d,fitting["outer_mm"] if fitting else d)
            height_envelope=max(d,fitting.get("height_mm",fitting["outer_mm"]) if fitting else d)
            z=-depth+bedding+height_envelope/2000+trench.uniform(0,.035)
            meta={**product,"diameter_m":round(d/1000,4),"center_z_m":round(z,4),
                  "center_x_m":round(x,4),"max_outer_mm":envelope,
                  "assembly_top_m":z+height_envelope/2000,"formation":"single","fittings":[]}
            direction=1 if x>=0 else -1
            side_room=width/2-abs(x)
            pipe_start=-6.;pipe_end=10.
            form=forced_form
            if form is None and label in (14,15) and not partial and (count==1 or j in (0,count-1)) and trench.random()<.62:
                modes=["tee"] if side_room>uc.TEE[d][1]/1000+.02 else []
                for angle,rows in uc.BENDS.items():
                    reach=rows[d][1]/1000
                    if side_room>reach*math.sin(math.radians(angle))+r+.025:
                        modes.append("elbow_"+str(angle))
                modes.append("endcap")
                if any(a==d for a,b in uc.REDUCER):modes.append("reducer")
                if modes:form=trench.choice(modes)
            if forced_form is not None:
                target_placed=True
            if form=="reducer":
                a,b=trench.choice([pair for pair in uc.REDUCER if pair[0]==d])
                length,end1,end2=uc.REDUCER[(a,b)]
                l=length/1000;small=b/2000;y=3.
                tube(label,(x,pipe_start,z),(x,y-l/2,z),r)
                begin=-l/2+end1/1000;finish=l/2-end2/1000
                assert begin<finish
                reducer_variant=random.Random(f"reducer:{seed}:{j}").choice(("linear","rounded_transition"))
                profile=[(-l/2,r),(begin,r)]
                if reducer_variant=="rounded_transition":
                    for t in (.20,.40,.60,.80):
                        blend=t*t*(3-2*t)
                        profile.append((begin+t*(finish-begin),r+(small-r)*blend))
                profile.extend([(finish,small),(l/2,small)])
                assert all(a[0]<b[0] and a[1]>=b[1] for a,b in zip(profile,profile[1:]))
                mark_fitting(profile_y(label,x,y,z,profile),"Reduktion")
                tube(label,(x,y+l/2,z),(x,pipe_end,z),small)
                meta["fittings"].append({"kind":"Reduktion","large_mm":a,"small_mm":b,
                    "length_mm":length,"source":uc.REDUCER_SOURCE,
                    "illustrative_shape_variant":reducer_variant})
            elif form and form.startswith("elbow_"):
                angle=int(form.split("_")[1]);theta_max=math.radians(angle)
                weld_end,overall=uc.BENDS[angle][d]
                reach=overall/1000;radius=1.5*d/1000;y=2.
                tangent=radius*math.tan(theta_max/2)
                # Nominal centre-to-end positions and centreline radius.
                # Detailed transition shape is an approximation, not CAD.
                start=(x,y-tangent,z)
                tube(label,(x,pipe_start,z),(x,y-reach,z),r)
                verts=[];faces=[];steps=24;segments=32
                for i in range(steps+1):
                    theta=theta_max*i/steps
                    cx=x+direction*radius*(1-math.cos(theta))
                    cy=y-tangent+radius*math.sin(theta)
                    for k in range(segments):
                        phi=2*math.pi*k/segments
                        verts.append((cx+direction*r*math.cos(phi)*math.cos(theta),
                                      cy-r*math.cos(phi)*math.sin(theta),z+r*math.sin(phi)))
                for i in range(steps):
                    for k in range(segments):
                        n=(k+1)%segments
                        faces.append((i*segments+k,(i+1)*segments+k,(i+1)*segments+n,i*segments+n))
                obj=mark_fitting(mesh(label,"PE_Bogen_"+str(angle),verts,faces),"Bogen_"+str(angle))
                for poly in obj.data.polygons:poly.use_smooth=True
                last=(x+direction*radius*(1-math.cos(theta_max)),
                      y-tangent+radius*math.sin(theta_max),z)
                end=(x+direction*reach*math.sin(theta_max),y+reach*math.cos(theta_max),z)
                # Include both fitting stubs in the same instance, not the
                # surrounding straight pipe. Skip zero-length stubs.
                if math.dist((x,y-reach,z),start)>1e-6:
                    fitting_component(tube(label,(x,y-reach,z),start,r),obj)
                if math.dist(last,end)>1e-6:
                    fitting_component(tube(label,last,end,r),obj)
                meta["fittings"].append({"kind":"Bogen_"+str(angle),"angle_deg":angle,
                    "outer_mm":d,"center_to_end_mm":overall,"weld_end_mm":weld_end,
                    "bend_radius_mm":1.5*d,"source":uc.BEND_SOURCES[angle],
                    "shape_kind":"nominal_envelope_approximation"})
            elif form=="endcap":
                length=uc.ENDCAP[d];l=length/1000;y=3.
                tube(label,(x,pipe_start,z),(x,y-l/2,z),r)
                mark_fitting(profile_y(label,x,y,z,[(-l/2,r),(l/2-min(r*.5,l*.25),r),(l/2,r*.76)]),"Endkappe")
                meta["fittings"].append({"kind":"Endkappe","outer_mm":d,"length_mm":length,
                    "source":uc.CAP_SOURCE,"shape_kind":"nominal_envelope_approximation"})
            else:
                if form!="tee":
                    tube(label,(x,pipe_start,z),(x,pipe_end,z),r)
                if form=="tee":
                    length,reach=uc.TEE[d];y=3.
                    # Split adjacent pipe at the tee ends: no coincident
                    # cylinders and no missing run from the instance mask.
                    tube(label,(x,pipe_start,z),(x,y-length/2000,z),r)
                    tube(label,(x,y+length/2000,z),(x,pipe_end,z),r)
                    tee=mark_fitting(tube(label,(x,y-length/2000,z),(x,y+length/2000,z),r),"T_Stueck_90")
                    fitting_component(tube(label,(x,y,z),(x+direction*reach/1000,y,z),r),tee)
                    meta["fittings"].append({"kind":"T_Stueck_90","outer_mm":d,"length_mm":length,
                        "center_to_branch_end_mm":reach,"source":uc.TEE_SOURCE})
                    if side_room>reach/1000+.025:
                        tube(17,(x+direction*reach/1000,y,z),(x+direction*side_room,y,z),r)
                        meta["house_connection_branch"]=True
            if fitting:
                y=trench.uniform(-2,0.5);l=fitting["length_mm"]/1000;rr=fitting["outer_mm"]/2000
                profile,variant=joint_profile(fitting["kind"],l,r,rr,random.Random(f"joint:{seed}:{j}"))
                obj=mark_fitting(profile_y(16,x,y,z,profile),fitting["kind"])
                if fitting["kind"]=="Elektroschweissmuffe" and variant=="recessed_terminals":
                    # Illustrative recessed connector posts. Keep all geometry
                    # inside the known outer envelope; dimensions not product CAD.
                    recess=r+(rr-r)*.30
                    cap_z=rr-(rr-r)*.12
                    post_radius=min(.004,(rr-r)*.25,math.sqrt(rr*rr-cap_z*cap_z)*.8,l*.04)
                    for sign in (-1,1):
                        yy=y+sign*l*.23
                        post=tube(16,(x,yy,z+recess-.001),(x,yy,z+cap_z),post_radius)
                        fitting_component(post,obj)
                        assert math.hypot(post_radius,cap_z)<=rr
                    fitting["illustrative_terminal_count"]=2
                if label==12:
                    # Body rings may have rounded rectangular or oval sections.
                    # Preserve circular cable entry rings and the documented
                    # maximum width and height, even for the boxier variant.
                    for vert in obj.data.vertices:
                        radial=math.hypot(vert.co.x-x,vert.co.z-z)
                        if abs(radial-rr)<1e-6:
                            dx=(vert.co.x-x)/rr;dz=(vert.co.z-z)/rr
                            exponent=.65 if variant=="rounded_box" else 1.
                            vert.co.x=x+rr*math.copysign(abs(dx)**exponent,dx)
                            vert.co.z=z+fitting["height_mm"]/2000*math.copysign(abs(dz)**exponent,dz)
                    obj.data.update()
                fitting["illustrative_shape_variant"]=variant
                meta["fittings"].append(fitting)
            utilities.append(meta)
        if not partial:
            # Exposed transverse service line crosses above the longitudinal
            # utilities. Clearance is synthetic geometry, not a laying rule.
            product=junction_rng.choice([p for p in uc.CATALOG if p["class_id"]==14 and p["outer_mm"] in (63,90)])
            radius=product["outer_mm"]/2000
            highest=max(u["assembly_top_m"] for u in utilities)
            clearance=junction_rng.uniform(.10,.18)
            z=highest+clearance+radius
            if z+radius<-.08 and (junction or seed%4==0):
                yy=(junction["start_y_m"]+junction["end_y_m"])/2 if junction else 5.0
                crossing_target=None
                # A non-branch crossing may pass over a fitting. Preserve
                # catalogue OD, vertical clearance and junction positions.
                if not junction:
                    bpy.context.view_layer.update()
                    candidates=[]
                    for ob in bpy.context.scene.objects:
                        if ob.type!="MESH" or not ob.get("fitting_kind"):continue
                        if ob.get("fitting_instance_id")!=ob.name:continue
                        py=[(ob.matrix_world@v.co).y for v in ob.data.vertices]
                        mid=(min(py)+max(py))*.5
                        if -3.4<=mid<=8.:candidates.append((ob.name,mid,ob["fitting_kind"]))
                    target_rng=random.Random(f"crossing_target:{seed}")
                    if candidates and target_rng.random()<.75:
                        _,yy,crossing_target=target_rng.choice(sorted(candidates))
                end_x=junction["outer_end_x_m"] if junction else width/2+.08
                start_x=-(width/2+.08) if end_x>0 else width/2+.08
                tube(17,(start_x,yy,z),(end_x,yy,z),radius)
                crossings.append({**product,"class_id":17,"underlying_catalog_class_id":14,
                    "start_x_m":start_x,"end_x_m":end_x,"y_m":yy,"center_z_m":z,
                    "min_vertical_gap_m":clearance,"highest_main_envelope_m":highest,
                    "connection_to_main_utility":False,
                    "over_fitting_kind":crossing_target,
                    "scope":"exposed existing service crossing; connection beyond excavation unknown"})
        if partial:
            # Backfill the far section with an opaque volume above all pipe tops.
            # The near section stays open; hidden utilities never label the image.
            fill_top=-depth+min(depth-.08,.57)
            if any(u["assembly_top_m"]>=fill_top for u in utilities):
                raise RuntimeError("Backfill below utility crown")
            box(7,(0,7.5,(-depth+fill_top)/2),(width+.20,9,fill_top+depth))
            box(8,(0,8.5,fill_top+.055),(width+.20,7,.11))
    # Assign surface wear after all assembly-specific coatings are set. No
    # geometry, catalogue dimensions, or semantic labels are changed here.
    assemblies={}
    for ob in bpy.context.scene.objects:
        if ob.type=="MESH" and ob.get("fitting_instance_id"):
            assemblies.setdefault(ob["fitting_instance_id"],[]).append(ob)
    wear_profiles={"light":(.66,.88,.12),"scuffed":(.48,.75,.32),
                   "muddy":(.31,.61,.22),"aged":(.42,.70,.48)}
    for index,(instance,parts) in enumerate(sorted(assemblies.items())):
        wr=random.Random(f"fitting_wear:{seed}:{index}")
        condition=wr.choice(tuple(wear_profiles))
        lo,hi,scratch=wear_profiles[condition]
        utility_detail["fitting_conditions"][condition]=utility_detail["fitting_conditions"].get(condition,0)+1
        kind=next(p["fitting_kind"] for p in parts if p.get("fitting_kind"))
        cache={}
        # Separate weather RNG: identical installed geometry and wear across visits.
        wet_rng=random.Random(f"fitting_wetness:{seed}:{index}")
        wetness=wet_rng.uniform(.45,.90) if weather=="wet" else 0.
        utility_detail["wet_fitting_assemblies"]+=int(wetness>0)
        for ob in parts:
            ob["fitting_condition"]=condition
            ob["fitting_wetness"]=wetness
            for slot,base in enumerate(list(ob.data.materials)):
                if base is None or not base.use_nodes:continue
                # Rust belongs to explicitly metallic castings only, never PE,
                # resin or heat-shrink. Undocumented saddle material is excluded.
                metal=kind in ("Schieber","Flanschverbindung") and base.name.startswith(("cast_housing","coated_valve_casting"))
                key=(base.name,metal)
                if key not in cache:
                    mat=base.copy();mat.name=f"{base.name}_wear_{index}_{condition}"
                    nd=mat.node_tree.nodes;lk=mat.node_tree.links
                    p=nd.get("Principled BSDF")
                    pos=nd.new("ShaderNodeNewGeometry").outputs["Position"]
                    noise=nd.new("ShaderNodeTexNoise")
                    noise.inputs["Scale"].default_value=wr.uniform(18.,42.)
                    noise.inputs["Detail"].default_value=3.
                    lk.new(pos,noise.inputs["Vector"])
                    ramp=nd.new("ShaderNodeMapRange");ramp.clamp=True
                    ramp.inputs["From Min"].default_value=lo
                    ramp.inputs["From Max"].default_value=hi
                    ramp.inputs["To Min"].default_value=0.
                    ramp.inputs["To Max"].default_value=.82
                    lk.new(noise.outputs["Fac"],ramp.inputs["Value"])
                    mix=nd.new("ShaderNodeMixRGB");mix.blend_type="MIX"
                    target=p.inputs["Base Color"]
                    if target.is_linked:lk.new(target.links[0].from_socket,mix.inputs[1])
                    else:mix.inputs[1].default_value=target.default_value
                    rust=metal and condition=="aged"
                    mix.inputs[2].default_value=(.24,.075,.025,1) if rust else wr.choice(((.15,.095,.051,1),(.24,.18,.11,1),(.12,.10,.08,1)))
                    lk.new(ramp.outputs["Result"],mix.inputs[0]);lk.new(mix.outputs[0],target)
                    rough=p.inputs["Roughness"];blend=nd.new("ShaderNodeMixRGB")
                    if rough.is_linked:lk.new(rough.links[0].from_socket,blend.inputs[1])
                    else:blend.inputs[1].default_value=(rough.default_value,)*3+(1.,)
                    blend.inputs[2].default_value=(.91,.91,.91,1.)
                    lk.new(ramp.outputs["Result"],blend.inputs[0]);lk.new(blend.outputs[0],rough)
                    bump=nd.new("ShaderNodeBump")
                    bump.inputs["Strength"].default_value=scratch
                    bump.inputs["Distance"].default_value=.0012
                    normal=p.inputs["Normal"]
                    if normal.is_linked:lk.new(normal.links[0].from_socket,bump.inputs["Normal"])
                    lk.new(noise.outputs["Fac"],bump.inputs["Height"]);lk.new(bump.outputs["Normal"],normal)
                    if wetness>0:
                        # Patchy water film over the existing wear/dirt shader.
                        # Use object-independent world scale and preserve all
                        # existing geometry, material labels and corrosion rules.
                        moisture=nd.new("ShaderNodeTexNoise")
                        moisture.inputs["Scale"].default_value=wet_rng.uniform(24.,65.)
                        moisture.inputs["Detail"].default_value=2.
                        lk.new(pos,moisture.inputs["Vector"])
                        film=nd.new("ShaderNodeMapRange");film.clamp=True
                        film.inputs["From Min"].default_value=.28
                        film.inputs["From Max"].default_value=.72
                        film.inputs["To Max"].default_value=wetness
                        lk.new(moisture.outputs["Fac"],film.inputs["Value"])
                        # Saturated dirt darkens; avoid making every material
                        # uniformly glossy or changing the semantic class.
                        dark=nd.new("ShaderNodeMixRGB");dark.blend_type="MULTIPLY"
                        lk.new(target.links[0].from_socket,dark.inputs[1])
                        dark.inputs[2].default_value=(.48,.53,.58,1)
                        lk.new(film.outputs["Result"],dark.inputs[0])
                        lk.new(dark.outputs[0],target)
                        wet_rough=nd.new("ShaderNodeMixRGB");wet_rough.blend_type="MIX"
                        lk.new(rough.links[0].from_socket,wet_rough.inputs[1])
                        wet_rough.inputs[2].default_value=(.12,.12,.12,1)
                        lk.new(film.outputs["Result"],wet_rough.inputs[0])
                        lk.new(wet_rough.outputs[0],rough)
                        # Thin water film adds dielectric reflections, including
                        # on otherwise matte PE and resin joint shells.
                        coat=p.inputs["Coat Weight"]
                        baseline=coat.default_value
                        coat_mix=nd.new("ShaderNodeMapRange");coat_mix.clamp=True
                        coat_mix.inputs["To Min"].default_value=baseline
                        coat_mix.inputs["To Max"].default_value=max(baseline,.82)
                        lk.new(film.outputs["Result"],coat_mix.inputs["Value"])
                        lk.new(coat_mix.outputs["Result"],coat)
                        p.inputs["Coat Roughness"].default_value=.09
                        p.inputs["Coat IOR"].default_value=1.333
                        utility_detail["wet_fitting_materials"]+=1
                    cache[key]=mat
                    utility_detail["weathered_materials"]+=1
                    utility_detail["corroded_materials"]+=int(rust)
                ob.data.materials[slot]=cache[key]
    assert sum(utility_detail["fitting_conditions"].values())==len(assemblies)
    assert utility_detail["wet_fitting_assemblies"]==(len(assemblies) if weather=="wet" else 0)
    assert 0<=utility_detail["wet_fitting_materials"]<=utility_detail["weathered_materials"]
    if weather=="wet" and assemblies:assert utility_detail["wet_fitting_materials"]>0
    if weather!="wet":assert utility_detail["wet_fitting_materials"]==0
    # Local, irregular bedding heaps can hide the lower portions of fittings.
    # Opaque soil is separate geometry, not painted pixels or a modified fitting.
    # Use a site-specific RNG so both visits preserve the same installed scene.
    if not closed and not partial and assemblies:
        bpy.context.view_layer.update()
        for index,(instance,parts) in enumerate(sorted(assemblies.items())):
            burial=random.Random(f"fitting_burial:{seed}:{index}")
            if burial.random()>=.45:continue
            points=[ob.matrix_world@v.co for ob in parts for v in ob.data.vertices]
            low=Vector(tuple(min(v[k] for v in points) for k in range(3)))
            high=Vector(tuple(max(v[k] for v in points) for k in range(3)))
            if high.z-low.z<.035:continue
            # Keep loose material inside the excavated footprint and below
            # the upper fitting silhouette. Avoid the curved approach.
            floor=-depth+bedding
            center=(low+high)*.5
            top=min(-.09,low.z+(high.z-low.z)*burial.uniform(.32,.58))
            if top<=floor+.015:continue
            x0=max(-width/2+.015,low.x-.12)
            x1=min(width/2-.015,high.x+.12)
            y0=max(-3.45,low.y-.18);y1=min(9.8,high.y+.18)
            if x1-x0<.08 or y1-y0<.08:continue
            verts=[];faces=[];n=12
            for iy in range(n+1):
                v=iy/n
                for ix in range(n+1):
                    u=ix/n
                    # Rounded mound with a broad interior and a sloped edge.
                    weight=min(1.,4*u,4*(1-u),4*v,4*(1-v))
                    height=floor+(top-floor)*weight*burial.uniform(.88,1.)
                    verts.append((x0+(x1-x0)*u,y0+(y1-y0)*v,height))
            for iy in range(n):
                for ix in range(n):
                    q=iy*(n+1)+ix
                    faces.append((q,q+1,q+n+2,q+n+1))
            # The perimeter rests on existing opaque bedding, so this mesh
            # does not introduce a transparent gap underneath the mound.
            mound=mesh(7,"local_fitting_backfill",verts,faces)
            mound["occludes_fitting_instance"]=instance
            assert mound.get("fitting_family_id") is None
            assert max(v[2] for v in verts)<high.z
            utility_detail["partial_burial_count"]+=1
            utility_detail["partial_burial_targets"].append({
                "kind":next(p["fitting_kind"] for p in parts if p.get("fitting_kind")),
                "cover_top_m":round(top,5),"fitting_top_m":round(high.z,5),
                "scope":"geometric cover; image visibility depends on camera"})
    assert utility_detail["partial_burial_count"]==len(utility_detail["partial_burial_targets"])
    if curvature:
        # Apply the same centreline mapping to terrain, bedding and utilities.
        # All fitting geometry lies in the straight portion (y >= -3.5).
        bpy.context.view_layer.update()
        for obj in list(bpy.context.scene.objects):
            if obj.type!="MESH":continue
            world=obj.matrix_world.copy();inverse=world.inverted()
            for v in obj.data.vertices:
                p=world@v.co
                v.co=inverse@route_point(p.x,p.y,p.z)
            obj.data.update()
        # Mathematical check: the local normal preserves the catalogue OD.
        for yy in (-11.,-8.,-5.,-3.5):
            p=route_point(-width/2,yy,0,False);q=route_point(width/2,yy,0,False)
            if abs((p-q).length-width)>1e-6:raise RuntimeError("Curved width changed")
    # Sidewalks and curbs are absent on fields and country roads.
    if not rural:
        curb_x=road_half if context=="narrow_street" else 4.82
        sidewalk_x=curb_x+.96
        for sign in (-1,1):
            box(5,(sign*sidewalk_x,0,.045),(1.72,24,.12))
            context_detail["sidewalks"]+=1
            for k in range(24):
                reference_group=f"curb:{sign}:{k}"
                box(3,(sign*curb_x,-11.5+k,.065),(.20,.985,.18))
                reference_group=None
                context_detail["curbs"]+=1
    elif context=="rural_road":
        for sign in (-1,1):
            box(6,(sign*5.0,0,-.02),(.6,24,.04))
    # Repaired binder is part of the asphalt surface. Overlapping coplanar
    # patch polygons previously produced solid black facets in phone views.
    if road_label==4:
        asphalt=mats[4].node_tree
        bs=asphalt.nodes.get("Principled BSDF")
        base=bs.inputs["Base Color"].links[0].from_socket
        coordinates=asphalt.nodes.new("ShaderNodeNewGeometry").outputs["Position"]
        stretch=asphalt.nodes.new("ShaderNodeVectorMath");stretch.operation="MULTIPLY"
        stretch.inputs[1].default_value=(1.9,.75,1)
        asphalt.links.new(coordinates,stretch.inputs[0])
        repair=asphalt.nodes.new("ShaderNodeTexNoise")
        repair.inputs["Scale"].default_value=.85
        repair.inputs["Detail"].default_value=3.5
        asphalt.links.new(stretch.outputs[0],repair.inputs["Vector"])
        edge=asphalt.nodes.new("ShaderNodeValToRGB")
        edge.color_ramp.elements[0].position=.60
        edge.color_ramp.elements[1].position=.635
        asphalt.links.new(repair.outputs["Fac"],edge.inputs[0])
        stain=asphalt.nodes.new("ShaderNodeMixRGB");stain.blend_type="MULTIPLY"
        stain.inputs[2].default_value=(.51,.54,.58,1)
        asphalt.links.new(base,stain.inputs[1]);asphalt.links.new(edge.outputs[0],stain.inputs[0])
        asphalt.links.new(stain.outputs[0],bs.inputs["Base Color"])
        # Fine, interrupted weathering cracks, limited to upward-facing asphalt.
        # World-space coordinates and a site-local RNG keep the same marks on
        # revisits. This is shading only, not a change to the metric geometry.
        crack_rng=random.Random(seed+774163)
        nd=asphalt.nodes;lk=asphalt.links
        distortion=nd.new("ShaderNodeTexNoise")
        distortion.inputs["Scale"].default_value=3.8
        distortion.inputs["Detail"].default_value=3.
        lk.new(coordinates,distortion.inputs["Vector"])
        offset=nd.new("ShaderNodeVectorMath");offset.operation="SCALE"
        offset.inputs["Scale"].default_value=.085
        lk.new(distortion.outputs["Color"],offset.inputs[0])
        warped=nd.new("ShaderNodeVectorMath");warped.operation="ADD"
        lk.new(coordinates,warped.inputs[0]);lk.new(offset.outputs["Vector"],warped.inputs[1])
        cells=nd.new("ShaderNodeTexVoronoi");cells.feature="DISTANCE_TO_EDGE"
        crack_scale=crack_rng.uniform(2.2,3.8)
        cells.inputs["Scale"].default_value=crack_scale
        lk.new(warped.outputs["Vector"],cells.inputs["Vector"])
        crack=nd.new("ShaderNodeMapRange");crack.clamp=True
        crack.inputs["From Min"].default_value=.003
        crack.inputs["From Max"].default_value=.018
        crack.inputs["To Min"].default_value=1.
        crack.inputs["To Max"].default_value=0.
        lk.new(cells.outputs["Distance"],crack.inputs["Value"])
        # Break the cellular network into irregular, intermittent segments.
        gate_noise=nd.new("ShaderNodeTexNoise")
        gate_noise.inputs["Scale"].default_value=1.6
        gate_noise.inputs["Detail"].default_value=2.5
        lk.new(coordinates,gate_noise.inputs["Vector"])
        gate=nd.new("ShaderNodeMapRange");gate.clamp=True
        gate.inputs["From Min"].default_value=.48
        gate.inputs["From Max"].default_value=.64
        lk.new(gate_noise.outputs["Fac"],gate.inputs["Value"])
        multiply=nd.new("ShaderNodeMath");multiply.operation="MULTIPLY"
        lk.new(crack.outputs["Result"],multiply.inputs[0])
        lk.new(gate.outputs["Result"],multiply.inputs[1])
        normal=nd.new("ShaderNodeNewGeometry")
        up=nd.new("ShaderNodeSeparateXYZ");lk.new(normal.outputs["True Normal"],up.inputs[0])
        top=nd.new("ShaderNodeMapRange");top.clamp=True
        top.inputs["From Min"].default_value=.65;top.inputs["From Max"].default_value=.95
        lk.new(up.outputs["Z"],top.inputs["Value"])
        visible=nd.new("ShaderNodeMath");visible.operation="MULTIPLY"
        lk.new(multiply.outputs[0],visible.inputs[0]);lk.new(top.outputs["Result"],visible.inputs[1])
        worn=nd.new("ShaderNodeMixRGB");worn.blend_type="MULTIPLY"
        worn.inputs[2].default_value=(.42,.43,.44,1)
        lk.new(visible.outputs[0],worn.inputs[0])
        lk.new(bs.inputs["Base Color"].links[0].from_socket,worn.inputs[1])
        lk.new(worn.outputs[0],bs.inputs["Base Color"])
        fissure=nd.new("ShaderNodeBump");fissure.invert=True
        fissure.inputs["Strength"].default_value=.28
        fissure.inputs["Distance"].default_value=.0015
        lk.new(visible.outputs[0],fissure.inputs["Height"])
        lk.new(bs.inputs["Normal"].links[0].from_socket,fissure.inputs["Normal"])
        lk.new(fissure.outputs["Normal"],bs.inputs["Normal"])
    # Transient construction surface clutter. Independent visit RNG keeps
    # stable reference geometry and catalogued utilities unchanged.
    dirt_rng=random.Random(seed+912073+visit*530039)
    surface_detail={"soil_heaps":0,"mud_patches":0,"track_imprints":0,
                    "asphalt_weathering_shader":"intermittent_warped_cracks_v1" if road_label==4 else "not_applicable",
                    "asphalt_crack_cell_scale":crack_scale if road_label==4 else None,
                    "soil_appearance_shader":"sediment_lenses_and_mineral_inclusions_v1",
                    "material_aging_shader":"masonry_mineral_deposits_and_iron_oxide_v1",
                    "mineral_grain_shader":"millimetre_exposed_aggregate_v59",
                    "mineral_grain_geometry_changed":False}
    def on_work_road(x,y,margin=.0):
        if abs(x)-margin<width/2+.24 or abs(x)+margin>min(4.35,road_half-.15) or abs(y)+margin>11.8:return False
        if branch_sign*x>0 and abs(y-4.95)<.65+margin and abs(x)-margin<3.85:return False
        return True
    def road_coord(x,y,z):
        return tuple(route_point(x,y,z)) if curvature else (x,y,z)
    mudmat=bpy.data.materials.new("tracked_mud");mudmat.use_nodes=True
    nd=mudmat.node_tree.nodes;lk=mudmat.node_tree.links
    bs=nd.get("Principled BSDF")
    bs.inputs["Roughness"].default_value=.38 if weather=="wet" else .85
    pos=nd.new("ShaderNodeNewGeometry").outputs["Position"]
    noise=nd.new("ShaderNodeTexNoise");noise.inputs["Scale"].default_value=38.
    noise.inputs["Detail"].default_value=4.
    lk.new(pos,noise.inputs["Vector"])
    ramp=nd.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements[0].color=(.055,.031,.018,1) if weather=="wet" else (.10,.060,.034,1)
    ramp.color_ramp.elements[1].color=(.20,.12,.07,1) if weather=="wet" else (.31,.20,.12,1)
    lk.new(noise.outputs["Fac"],ramp.inputs[0]);lk.new(ramp.outputs[0],bs.inputs["Base Color"])
    bump=nd.new("ShaderNodeBump");bump.inputs["Strength"].default_value=.22
    bump.inputs["Distance"].default_value=.006
    lk.new(noise.outputs["Fac"],bump.inputs["Height"]);lk.new(bump.outputs["Normal"],bs.inputs["Normal"])
    def mud_mesh(label,name,verts,faces):
        ob=mesh(label,name,verts,faces)
        ob.data.materials.clear();ob.data.materials.append(mudmat)
        return ob
    # Broad, low mud patches with ragged perimeter; class soil, not a landmark.
    for i in range(10):
        x=dirt_rng.choice((-1,1))*dirt_rng.uniform(1.7,3.8);y=dirt_rng.uniform(-9.8,9.8)
        rx=dirt_rng.uniform(.13,.42);ry=dirt_rng.uniform(.20,.75)
        if not on_work_road(x,y,max(rx,ry)*1.25):continue
        vs=[road_coord(x,y,.012)]
        # Correlate neighbouring radii to form smears instead of spiky discs.
        radii=[dirt_rng.uniform(.62,1.18) for _ in range(26)]
        for k,radius in enumerate(radii):
            ang=math.tau*k/26
            rr=(radii[k-1]+2*radius+radii[(k+1)%26])/4
            vs.append(road_coord(x+rx*rr*math.cos(ang),y+ry*rr*math.sin(ang),.004))
        patch=mud_mesh(8,"mud_smear",vs,[(0,k+1,1+(k+1)%26) for k in range(26)])
        if road_label==8:patch.data.materials[0]=mats[8]
        surface_detail["mud_patches"]+=1
    # Twin tyre runs. Missing tread blocks and slight meander avoid perfect stripes.
    tread_verts=[];tread_faces=[]
    for run in range(2):
        side=dirt_rng.choice((-1,1));center=side*dirt_rng.uniform(2.35,2.95)
        for k in range(75):
            y=-10+k*.26
            for wheel in (-1,1):
                x=center+wheel*.43+.14*math.sin(y*.35+run)
                if not on_work_road(x,y,.15) or dirt_rng.random()<.30:continue
                for offset in (-1,1):
                    if dirt_rng.random()<.20:continue
                    xx=x+offset*.047;yy=y+offset*.016
                    length=dirt_rng.uniform(.45,1.05)
                    spread=dirt_rng.uniform(.42,.91)
                    a=len(tread_verts)
                    for dx,dy in ((-.047,-.050),(.047,-.022),(.047,.050),(-.047,.022)):
                        tread_verts.append(road_coord(xx+dx*spread,yy+dy*length*offset,.0045))
                    tread_faces.append((a,a+1,a+2,a+3))
                    surface_detail["track_imprints"]+=1
    if tread_faces:mud_mesh(8,"broken_tyre_tread",tread_verts,tread_faces)
    # Fractured pieces of removed pavement collect in groups near the cut.
    debris=random.Random(seed+visit*73013+9233)
    chips=[];faces=[]
    if not closed and road_label in (4,5):
        for _ in range(7):
            x=debris.choice((-1,1))*debris.uniform(1.2,2.4);y=debris.uniform(-9,9)
            if not on_work_road(x,y,.44):continue
            for _ in range(debris.randint(3,8)):
                cx=x+debris.uniform(-.24,.24);cy=y+debris.uniform(-.32,.32)
                r=debris.uniform(.022,.11);angle=debris.uniform(0,math.tau)
                count=debris.randint(4,7);offset=len(chips)
                rim=[]
                for k in range(count):
                    theta=angle+math.tau*k/count
                    radius=r*debris.uniform(.65,1.1)
                    rim.append((cx+radius*math.cos(theta),cy+.7*radius*math.sin(theta)))
                for xx,yy in rim:chips.append(road_coord(xx,yy,.003))
                for xx,yy in rim:chips.append(road_coord(xx,yy,.01+.20*r+(xx-cx)*.09))
                faces.append(tuple(offset+count+k for k in range(count)))
                for k in range(count):
                    n=(k+1)%count;faces.append((offset+k,offset+n,offset+n+count,offset+k+count))
        if chips:
            chunks=mesh(21,"loose_demolition_fragments",chips,faces)
            chunks.data.materials.clear();chunks.data.materials.append(mats[road_label])
            chunks.data.materials.append(mats[6])
            for face in chunks.data.polygons:
                if abs(face.normal.z)<.6:face.material_index=1
    # Mounded excavated soil: continuous triangulated surface with irregular
    # footprint, several heights and fine relief. No solid primitive boulders.
    if not closed:
        for i in range(6):
            x=dirt_rng.choice((-1,1))*dirt_rng.uniform(1.75,3.25);y=dirt_rng.uniform(-9.8,9.8)
            rx=dirt_rng.uniform(.32,.54);ry=dirt_rng.uniform(.48,.88)
            if not on_work_road(x,y,max(rx,ry)*1.3):continue
            h=dirt_rng.uniform(.18,.48);n=24;rings=6
            vs=[road_coord(x,y,h)];fs=[]
            factors=[dirt_rng.uniform(.80,1.12) for _ in range(n)]
            for j in range(1,rings+1):
                t=j/rings
                for k in range(n):
                    ang=2*math.pi*k/n
                    rr=factors[k]*t
                    z=.003+h*(1-t*t)**1.35
                    if j<rings:z+=dirt_rng.uniform(-.026,.028)
                    vs.append(road_coord(x+rx*rr*math.cos(ang),y+ry*rr*math.sin(ang),max(.003,z)))
            for k in range(n):fs.append((0,k+1,1+(k+1)%n))
            for j in range(rings-1):
                for k in range(n):
                    a=1+j*n+k;b=1+j*n+(k+1)%n
                    fs.extend([(a,b,b+n),(a,b+n,a+n)])
            ob=mesh(8,"excavated_soil_heap",vs,fs)
            for poly in ob.data.polygons:poly.use_smooth=True
            surface_detail["soil_heaps"]+=1
    if weather=="wet":
        # Reflective irregular puddles: unknown class, never stable candidates.
        water=bpy.data.materials.new("wet_puddle");water.use_nodes=True
        wp=water.node_tree.nodes.get("Principled BSDF")
        wp.inputs["Base Color"].default_value=(.045,.055,.06,1)
        wp.inputs["Roughness"].default_value=.075
        wp.inputs["Metallic"].default_value=0.
        wp.inputs["IOR"].default_value=1.333
        ripple=water.node_tree.nodes.new("ShaderNodeTexNoise")
        position=water.node_tree.nodes.new("ShaderNodeNewGeometry").outputs["Position"]
        water.node_tree.links.new(position,ripple.inputs["Vector"])
        ripple.inputs["Scale"].default_value=32.
        normal=water.node_tree.nodes.new("ShaderNodeBump")
        normal.inputs["Distance"].default_value=.0007
        water.node_tree.links.new(ripple.outputs["Fac"],normal.inputs["Height"])
        water.node_tree.links.new(normal.outputs["Normal"],wp.inputs["Normal"])
        for j in range(6):
            x=wr.choice([-1,1])*wr.uniform(2.,4.4);y=wr.uniform(-9,9)
            rx=wr.uniform(.18,.65);ry=wr.uniform(.25,1.1)
            if not on_work_road(x,y,max(rx,ry)*1.15):continue
            verts=[road_coord(x,y,.012)]
            for k in range(20):
                angle=2*math.pi*k/20;radius=wr.uniform(.75,1.15)
                verts.append(road_coord(x+rx*radius*math.cos(angle),y+ry*radius*math.sin(angle),.012))
            ob=mesh(0,"unknown_puddle",verts,[(0,k+1,1+(k+1)%20) for k in range(20)])
            ob.data.materials.clear();ob.data.materials.append(water)
    # Separate houses with varied facade finishes, storeys, plinths and rooflines.
    def plain(name,color,rough=.75):
        mat=bpy.data.materials.new(name);mat.use_nodes=True
        p=mat.node_tree.nodes.get("Principled BSDF")
        p.inputs["Base Color"].default_value=(*color,1)
        p.inputs["Roughness"].default_value=rough
        return mat
    def finish(obj,mat):
        obj.data.materials.clear();obj.data.materials.append(mat);return obj
    def textured_finish(name,color,scale,rough=.8):
        mat=plain(name,color,rough)
        nodes=mat.node_tree.nodes;links=mat.node_tree.links
        p=nodes.get("Principled BSDF")
        pos=nodes.new("ShaderNodeNewGeometry").outputs["Position"]
        fine=nodes.new("ShaderNodeTexNoise")
        fine.inputs["Scale"].default_value=scale
        fine.inputs["Detail"].default_value=3.
        links.new(pos,fine.inputs["Vector"])
        coarse=nodes.new("ShaderNodeTexNoise")
        coarse.inputs["Scale"].default_value=1.4
        links.new(pos,coarse.inputs["Vector"])
        ramp=nodes.new("ShaderNodeValToRGB")
        ramp.color_ramp.elements[0].color=(*(v*.63 for v in color),1)
        ramp.color_ramp.elements[1].color=(*(min(1,v*1.12) for v in color),1)
        links.new(coarse.outputs["Fac"],ramp.inputs["Fac"])
        links.new(ramp.outputs[0],p.inputs["Base Color"])
        bump=nodes.new("ShaderNodeBump")
        bump.inputs["Strength"].default_value=.32;bump.inputs["Distance"].default_value=.006
        links.new(fine.outputs["Fac"],bump.inputs["Height"])
        links.new(bump.outputs["Normal"],p.inputs["Normal"])
        return mat
    facades=[textured_finish("cream_plaster",(.65,.56,.42),105),
             textured_finish("grey_plaster",(.40,.44,.47),85),
             textured_finish("warm_plaster",(.53,.32,.20),92),mats[1],
             textured_finish("white_render",(.75,.72,.64),110)]
    darkroof=textured_finish("roof_tiles",(.13,.065,.045),45)
    roofgrey=textured_finish("slate_roof",(.09,.10,.12),55)
    plinth=textured_finish("stone_plinth",(.18,.19,.19),50)
    # Rain streaks are long in Z and strongest in the splash zone near
    # grade. Keep the existing plaster pores, brick bonds and stone relief.
    for facade in (*facades,plinth):
        tree=facade.node_tree;bs=tree.nodes.get("Principled BSDF")
        color=bs.inputs["Base Color"].links[0].from_socket
        position=tree.nodes.new("ShaderNodeNewGeometry").outputs["Position"]
        stretch=tree.nodes.new("ShaderNodeVectorMath");stretch.operation="MULTIPLY"
        stretch.inputs[1].default_value=(6.,6.,.65)
        tree.links.new(position,stretch.inputs[0])
        rivulets=tree.nodes.new("ShaderNodeTexNoise")
        rivulets.inputs["Scale"].default_value=1.5
        tree.links.new(stretch.outputs[0],rivulets.inputs["Vector"])
        height=tree.nodes.new("ShaderNodeSeparateXYZ");tree.links.new(position,height.inputs[0])
        splash=tree.nodes.new("ShaderNodeMapRange")
        splash.inputs["From Max"].default_value=1.25
        splash.inputs["To Min"].default_value=.82;splash.inputs["To Max"].default_value=.13
        tree.links.new(height.outputs["Z"],splash.inputs["Value"])
        strength=tree.nodes.new("ShaderNodeMath");strength.operation="MULTIPLY"
        tree.links.new(rivulets.outputs["Fac"],strength.inputs[0])
        tree.links.new(splash.outputs[0],strength.inputs[1])
        damp=tree.nodes.new("ShaderNodeMixRGB");damp.blend_type="MULTIPLY"
        damp.inputs[2].default_value=(.36,.32,.27,1)
        tree.links.new(strength.outputs[0],damp.inputs[0]);tree.links.new(color,damp.inputs[1])
        tree.links.new(damp.outputs[0],bs.inputs["Base Color"])
    frames=plain("window_frame",(.63,.62,.56))
    door=textured_finish("door",(.12,.08,.045),25,.55)
    gutter=plain("zinc_gutter",(.29,.31,.32),.34)
    trim=plain("light_stone_trim",(.55,.53,.47))
    glass=bpy.data.materials.new("window_panel");glass.use_nodes=True
    shader=glass.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value=(.035,.055,.075,1)
    shader.inputs["Roughness"].default_value=.19
    shader.inputs["Metallic"].default_value=.42
    # V49: distinct glazing finishes and fixed facade details. Use a separate
    # site RNG so new choices never move the original building or its windows.
    glazing_finishes=[glass]
    for name,color,roughness in (
            ("window_cool_reflection",(.065,.105,.15),.14),
            ("window_neutral_reflection",(.075,.085,.09),.23),
            ("window_dark_reflection",(.025,.037,.048),.17)):
        mat=plain(name,color,roughness)
        bs=mat.node_tree.nodes.get("Principled BSDF")
        bs.inputs["Metallic"].default_value=.28
        glazing_finishes.append(mat)
    shutter_finish=textured_finish("roller_shutter_painted_metal",(.31,.32,.30),95,.55)
    facade_rng=random.Random(seed+659321)
    district=("detached_houses","historic_rowhouses","apartment_street","mixed_commercial")[seed%4]
    architecture_detail={"district":district,"houses":0,"flat_roofs":0,"pitched_roofs":0,
                         "balconies":0,"garage_doors":0,"street_lamps":0,"address_plaques":0,
                         "detailed_windows":0,"roller_shutters":0,"shutter_slats":0,
                         "downpipe_brackets":0,"door_handles":0,"entry_lights":0}
    for house in range(0 if rural or context=="industrial" else 3):
        reference_group=f"building:{house}"
        y=-8+house*8
        height=urban.choice({"detached_houses":[4.2,4.8,5.5],"historic_rowhouses":[6.2,7.2,8.0],
                             "apartment_street":[7.5,8.5,9.3],"mixed_commercial":[4.8,6.2,7.4]}[district])
        architecture_detail["houses"]+=1
        material=urban.choice(facades)
        # Independent site-stable dimensions; no visit/weather RNG in geometry.
        front=-(road_half+1.85 if context=="narrow_street" else 6.42)-architecture.uniform(0,.35)
        if district=="detached_houses":front-=architecture.uniform(.10,.9)
        span=architecture.uniform(5.5,6.6) if district=="detached_houses" else architecture.uniform(7.5,7.85)
        depth_house=architecture.uniform(4.5,6.7)
        back=front-depth_house
        center=(front+back)/2
        ridge=height+architecture.uniform(1.35,2.1)
        roofmat=architecture.choice([darkroof,roofgrey])
        finish(box(1,(center,y,height/2),(depth_house,span,height)),material)
        finish(box(1,(front+.045,y,.36),(.12,span,.72)),plinth)
        verts=[(back-.18,y-span/2-.16,height),(front+.20,y-span/2-.16,height),(center,y-span/2-.16,ridge),
               (back-.18,y+span/2+.16,height),(front+.20,y+span/2+.16,height),(center,y+span/2+.16,ridge)]
        flat=(district=="apartment_street" or (district=="mixed_commercial" and house!=1))
        if flat:
            finish(box(1,(center,y,height+.10),(depth_house+.20,span+.18,.20)),roofgrey)
            for x in (back,front):
                finish(box(1,(x,y,height+.32),(.17,span,.36)),plinth)
            for sy in (-1,1):
                finish(box(1,(center,y+sy*span/2,height+.32),(depth_house,.17,.36)),plinth)
            finish(box(1,(center-.4,y+.7,height+.40),(.48,.58,.55)),gutter)
            architecture_detail["flat_roofs"]+=1
        else:
            finish(mesh(1,"pitched_roof",verts,[(0,2,1),(3,4,5),(0,3,5,2),(2,5,4,1),(0,1,4,3)]),roofmat)
            architecture_detail["pitched_roofs"]+=1
        # Roof tile ridges and verge: raised strips on the visible roof slope.
        tileverts=[];tilefaces=[]
        for k in range(1,13):
            t=k/13
            xx=front+.20+(center-front-.20)*t
            zz=height+(ridge-height)*t+.012
            for j in range(1,23):
                yy=y-span/2+(j-.5)*span/23
                shift=(span/46 if k%2 else 0)
                yy=min(y+span/2-.06,yy+shift)
                a=len(tileverts)
                tileverts.extend([(xx-.023,yy-.07,zz),(xx+.023,yy-.07,zz),
                                  (xx+.023,yy+.07,zz+.012),(xx-.023,yy+.07,zz+.012)])
                tilefaces.append((a,a+1,a+2,a+3))
        if not flat:finish(mesh(1,"roof_tile_relief",tileverts,tilefaces),roofmat)
        finish(tube(2,(front+.23,y-span/2,height-.045),(front+.23,y+span/2,height-.045),.065),gutter)
        pipe_y=y+architecture.choice([-1,1])*(span/2-.20)
        finish(tube(2,(front+.085,pipe_y,.18),(front+.085,pipe_y,height-.12),.048),gutter)
        for bracket_z in (.50,height*.45,height-.38):
            # Wall mount and narrow pipe collar; no free-floating ornaments.
            finish(box(2,(front+.035,pipe_y,bracket_z),(.07,.12,.038)),gutter)
            finish(tube(2,(front+.085,pipe_y,bracket_z-.015),
                        (front+.085,pipe_y,bracket_z+.015),.058),gutter)
            architecture_detail["downpipe_brackets"]+=1
        if not flat:finish(box(1,(center-.4,y+.7,ridge-.1),(.48,.58,1.35)),mats[1])
        dy=y+architecture.uniform(-.6,.6)
        door_w=architecture.uniform(.90,1.10)
        finish(box(2,(front+.035,dy,1.10),(.10,door_w+.16,2.20)),trim)
        finish(box(2,(front+.095,dy,1.10),(.045,door_w,2.08)),door)
        finish(box(2,(front+.13,dy+door_w*.34,1.03),(.05,.07,.07)),gutter)
        finish(tube(2,(front+.15,dy+door_w*.34,1.03),
                    (front+.15,dy+door_w*.20,1.03),.013),gutter)
        architecture_detail["door_handles"]+=1
        if facade_rng.random()<.75 and height>2.65:
            finish(box(2,(front+.085,dy,2.38),(.10,.19,.12)),gutter)
            finish(box(2,(front+.14,dy,2.38),(.025,.15,.075)),frames)
            architecture_detail["entry_lights"]+=1
        for k in range(2):
            finish(box(2,(front+.18+k*.14,dy,.10-k*.04),(.38,door_w+.26,.12-k*.04)),plinth)
        # Window sizes, spacing, shutters and sills vary by house and floor.
        window_w=architecture.uniform(.85,1.25)
        window_h=architecture.uniform(1.18,1.50)
        levels=(1.65,3.55) if height<5.8 else tuple(1.65+2.35*k for k in range(1+int((height-2.4)/2.35)))
        for offset in (-span*.30,span*.30):
            for z in levels:
                wy=y+offset+architecture.uniform(-.12,.12)
                finish(box(2,(front+.035,wy,z),(.10,window_w+.13,window_h+.12)),trim)
                finish(box(2,(front+.095,wy,z),(.08,window_w,window_h)),frames)
                finish(box(2,(front+.145,wy,z),(.023,window_w-.15,window_h-.15)),
                       facade_rng.choice(glazing_finishes))
                architecture_detail["detailed_windows"]+=1
                # Partially closed external roller shutters provide realistic
                # facade variation, not a feature baked into a class texture.
                if district!="historic_rowhouses" and facade_rng.random()<.35:
                    clear_h=window_h-.15;clear_w=window_w-.15
                    shutter_h=clear_h*facade_rng.uniform(.24,.62)
                    top=z+clear_h/2
                    count=max(1,int(shutter_h/.045))
                    for slat in range(count):
                        pitch=shutter_h/count
                        finish(box(2,(front+.195,wy,top-(slat+.5)*pitch),
                                   (.025,clear_w,pitch*.88)),shutter_finish)
                    architecture_detail["roller_shutters"]+=1
                    architecture_detail["shutter_slats"]+=count
                finish(box(2,(front+.164,wy,z),(.04,.04,window_h-.14)),frames)
                finish(box(2,(front+.164,wy,z),(.04,window_w-.14,.045)),frames)
                finish(box(2,(front+.12,wy,z-window_h/2-.05),(.29,window_w+.26,.075)),plinth)
                if architecture.random()<.30:
                    for side in (-1,1):
                        sy=wy+side*(window_w/2+.18)
                        finish(box(2,(front+.08,sy,z),(.085,.29,window_h)),door)
        if district=="historic_rowhouses":
            for z in (2.65,5.0):
                if z<height-.3:
                    finish(box(1,(front+.07,y,z),(.15,span,.12)),trim)
            for sy in (-1,1):
                for z in (1.1,2.1,3.1,4.1,5.1):
                    finish(box(1,(front+.06,y+sy*(span/2-.16),z),(.15,.27,.25)),trim)
        if district=="apartment_street":
            for z in levels[1:]:
                if z+.8>=height:continue
                for off in (-span*.30,span*.30):
                    wy=y+off
                    finish(box(2,(front+.50,wy,z-.83),(.97,1.67,.17)),plinth)
                    for sy in (-1,1):
                        finish(box(2,(front+.53,wy+sy*.78,z-.39),(.92,.065,.72)),frames)
                    for k in range(9):
                        finish(box(2,(front+.98,wy-.72+k*.18,z-.40),(.045,.045,.72)),gutter)
                    finish(box(2,(front+.98,wy,z-.04),(.07,1.64,.07)),gutter)
                    architecture_detail["balconies"]+=1
        if district=="mixed_commercial" and house!=1:
            wy=y+span*.23
            finish(box(2,(front+.22,wy,1.18),(.22,2.35,2.34)),frames)
            for k in range(12):
                finish(box(2,(front+.35,wy,.16+k*.18),(.055,2.12,.14)),gutter)
            finish(box(2,(front+.57,wy,2.48),(.70,2.6,.12)),plinth)
            architecture_detail["garage_doors"]+=1
        finish(box(2,(front+.15,dy-.72,1.62),(.035,.22,.15)),trim)
        for k in range(2+house%2):
            finish(box(2,(front+.172,dy-.78+k*.047,1.62),(.012,.025,.085)),plinth)
        architecture_detail["address_plaques"]+=1
        # Fixed wall-mounted utility cabinet and ventilation grille.
        if architecture.random()<.65:
            yy=y+span*.43
            finish(box(2,(front+.12,yy,.85),(.20,.36,.48)),gutter)
            for k in range(4):finish(box(2,(front+.235,yy,.75+k*.065),(.018,.28,.014)),plinth)
    assert architecture_detail["downpipe_brackets"]==3*architecture_detail["houses"]
    assert architecture_detail["door_handles"]==architecture_detail["houses"]
    assert architecture_detail["roller_shutters"]<=architecture_detail["detailed_windows"]
    assert architecture_detail["shutter_slats"]>=architecture_detail["roller_shutters"]
    reference_group=None
    lampmetal=plain("streetlamp_galvanized",(.29,.32,.34),.48)
    lampmetal.node_tree.nodes.get("Principled BSDF").inputs["Metallic"].default_value=.55
    for j in range(0 if rural else 3):
        reference_group=f"streetlamp:{j}"
        sx=(-1 if j%2==0 else 1)*(road_half+.45 if context=="narrow_street" else 5.35)
        sy=-9+9*j
        h=4.2 if district=="detached_houses" else 5.2
        finish(tube(2,(sx,sy,.02),(sx,sy,h),.064),lampmetal)
        finish(tube(2,(sx,sy,.02),(sx,sy,.19),.115),plinth)
        end=(sx-math.copysign(.65,sx),sy,h+.12)
        finish(tube(2,(sx,sy,h),end,.035),lampmetal)
        finish(box(2,end,(.42,.19,.09)),gutter)
        architecture_detail["street_lamps"]+=1
    reference_group=None
    for j,y in enumerate(() if rural else (-2,4,8)):
        reference_group=f"cover:{j}"
        x=urban.choice([-1,1])*urban.uniform(1.7,3.8)
        r=urban.uniform(.24,.35)
        if j==2:
            box(18,(x,y,.035),(.40,.55,.055))
            for k in range(5):finish(box(18,(x,y-.20+k*.10,.067),(.32,.025,.009)),plinth)
        else:
            tube(18,(x,y,.005),(x,y,.045),r)
            tube(18,(x,y,.045),(x,y,.054),r*.84)
            for k in range(5):
                finish(box(18,(x,y+(k-2)*r*.25,.058),(r*1.25,.025,.008)),plinth)
    reference_group=None
    # Detailed mobile objects use independent visit RNG; all subparts share
    # their parent's semantic label, including glass, metal and clothing.
    rubber=textured_finish("track_rubber",(.035,.035,.038),110,.88)
    steel=textured_finish("machine_steel",(.20,.22,.24),85,.45)
    steel.node_tree.nodes.get("Principled BSDF").inputs["Metallic"].default_value=.68
    chrome=plain("hydraulic_chrome",(.48,.51,.53),.19)
    chrome.node_tree.nodes.get("Principled BSDF").inputs["Metallic"].default_value=.94
    cabglass=plain("cab_dark_glazing",(.035,.065,.075),.18)
    # Thin glazing mixes an untinted straight-through ray with Fresnel
    # reflections. This does not refract an entire cab-sized solid.
    glazing=cabglass.node_tree.nodes
    glinks=cabglass.node_tree.links
    gloss=glazing.new("ShaderNodeBsdfGlossy")
    gloss.inputs["Roughness"].default_value=.055
    transmit=glazing.new("ShaderNodeBsdfTransparent")
    transmit.inputs["Color"].default_value=(.82,.91,.92,1)
    fresnel=glazing.new("ShaderNodeFresnel");fresnel.inputs["IOR"].default_value=1.52
    blend=glazing.new("ShaderNodeMixShader")
    glinks.new(fresnel.outputs[0],blend.inputs[0]);glinks.new(transmit.outputs[0],blend.inputs[1])
    glinks.new(gloss.outputs[0],blend.inputs[2])
    glinks.new(blend.outputs[0],glazing.get("Material Output").inputs["Surface"])
    paint=textured_finish("excavator_paint",mr.choice([(.68,.39,.035),(.70,.20,.035),(.36,.43,.12)]),95,.43)
    workmud=textured_finish("machine_dried_mud",(.17,.115,.065),64,.93)
    machine_detail={"machines":0,"rounded_panels":0,"track_links":0,"hydraulic_hoses":0,"bucket_teeth":0,
                    "cab_mirrors":0,"windscreen_wipers":0,"hose_ferrules":0,"bucket_reinforcements":0,
                    "track_tread_bars":0}
    black=plain("work_boots",(.035,.03,.025))
    cloth=plain("workwear",mr.choice([(.10,.15,.23),(.22,.23,.21),(.10,.22,.17)]))
    vest=plain("hi_vis",mr.choice([(.85,.38,.025),(.62,.75,.035)]))
    reflective=plain("reflective_band",(.67,.70,.65),.34)
    skin=plain("skin",mr.choice([(.45,.25,.14),(.62,.40,.25),(.25,.15,.085)]))
    helmet=plain("hard_hat",mr.choice([(.85,.79,.60),(.86,.64,.035),(.85,.20,.045)]),.38)
    wood=plain("tool_wood",(.28,.16,.075))
    def ellipsoid(label,loc,scale,mat):
        bpy.ops.mesh.primitive_uv_sphere_add(segments=16,ring_count=8,radius=1,location=loc)
        ob=bpy.context.object;ob.scale=scale
        for face in ob.data.polygons:face.use_smooth=True
        return finish(tag(ob,label),mat)
    def part(label,loc,size,mat):
        ob=finish(box(label,loc,size),mat)
        if label==20 and min(size)>.035:
            bevel=ob.modifiers.new("manufactured rounded edges","BEVEL")
            bevel.width=min(.032,min(size)*.14);bevel.segments=2
            bevel.limit_method="ANGLE"
            ob.modifiers.new("weighted panel normals","WEIGHTED_NORMAL")
            machine_detail["rounded_panels"]+=1
        return ob
    def rod(label,a,b,r,mat):
        return finish(tube(label,a,b,r),mat)
    if mr.random()<.88:
        machine_detail["machines"]+=1
        x=mr.choice([-1,1])*2.65;y=mr.uniform(-1,5)
        for side in (-1,1):
            xx=x+side*.66
            # Continuous track around end sprockets, with actual rounded return.
            part(20,(xx,y,.28),(.33,1.90,.32),rubber)
            for yy in (y-.94,y+.94):
                rod(20,(xx-.19,yy,.28),(xx+.19,yy,.28),.24,rubber)
                rod(20,(xx-.215,yy,.28),(xx+.215,yy,.28),.18,steel)
                rod(20,(xx-.235,yy,.28),(xx+.235,yy,.28),.075,chrome)
            for k in range(15):
                yy=y-.94+k*(1.88/14)
                for zz in (.045,.515):
                    part(20,(xx,yy,zz),(.43,.11,.041),steel)
                    machine_detail["track_links"]+=1
                # Raised transverse grouser on each visible upper steel shoe.
                # All details remain in the mobile-object mask, never anchors.
                part(20,(xx,yy,.542),(.39,.022,.015),steel)
                machine_detail["track_tread_bars"]+=1
            for end in (-1,1):
                for k in range(1,7):
                    a=k*math.pi/7
                    yy=y+end*(.94+.235*math.sin(a))
                    zz=.28+.235*math.cos(a)
                    shoe=part(20,(xx,yy,zz),(.43,.102,.041),steel)
                    shoe.rotation_euler.x=-end*a
                    machine_detail["track_links"]+=1
            for yy in (y-.70,y-.35,y,y+.35,y+.70):
                rod(20,(xx-.185,yy,.19),(xx+.185,yy,.19),.115,steel)
                rod(20,(xx-.205,yy,.19),(xx+.205,yy,.19),.055,chrome)
            for k in range(4):
                part(20,(xx+side*.18,y-.66+k*.44,.13),(.035,.17,.075),workmud)
        part(20,(x,y,.61),(1.24,1.66,.25),steel)
        rod(20,(x,y,.71),(x,y,.85),.56,steel)
        part(20,(x,y+.35,1.03),(1.42,1.38,.55),paint)
        ellipsoid(20,(x,y+.79,1.03),(.69,.48,.30),paint)
        # Recessed radiator bank and protective ribs on the engine hood.
        part(20,(x-.716,y+.44,1.06),(.018,.67,.29),rubber)
        for k in range(8):
            part(20,(x-.733,y+.16+k*.08,1.06),(.018,.024,.27),paint)
        rod(20,(x+.12,y+.91,1.26),(x+.12,y+.91,1.43),.034,steel)
        cx=x+.28
        # Hollow glazed cab with a raked windscreen; the opening behind a
        # pane reveals the operator seat instead of a solid dark cuboid.
        cab_bottom=1.02;cab_top=1.84
        cab_vertices=[(cx+dx,y+dy,z) for z,front in ((cab_bottom,-.86),(cab_top,-.77))
                      for dx,dy in ((-.32,front),(.32,front),(.32,-.09),(-.32,-.09))]
        cab_faces=[(j,(j+1)%4,(j+1)%4+4,j+4) for j in range(4)]
        finish(mesh(20,"cab_window_panes",cab_vertices,cab_faces),cabglass)
        part(20,(cx,y-.47,.93),(.68,.76,.19),paint)
        part(20,(cx,y-.37,1.14),(.37,.33,.09),rubber)
        seat=part(20,(cx,y-.21,1.30),(.37,.08,.32),rubber)
        seat.rotation_euler.x=-.12
        for dx in (-.23,.23):
            rod(20,(cx+dx,y-.53,1.10),(cx+dx,y-.56,1.27),.014,steel)
            ellipsoid(20,(cx+dx,y-.56,1.27),(.023,.023,.032),rubber)
        for dx in (-.35,.35):
            for dy in (-.38,.38):
                part(20,(cx+dx,y-.45+dy,1.31),(.045,.045,1.13),steel)
        part(20,(cx,y-.45,1.88),(.78,.86,.10),paint)
        part(20,(cx,y-.83,1.27),(.72,.035,.045),steel)
        for k in range(7):part(20,(x-.72,y+.10+k*.095,1.08),(.022,.048,.19),rubber)
        # Cab door seam, lower steps, handrails, work lights and exhaust.
        part(20,(cx+.37,y-.45,1.29),(.025,.68,.025),rubber)
        rod(20,(cx+.39,y-.32,1.28),(cx+.39,y-.13,1.28),.018,steel)
        for zz in (.48,.69):part(20,(cx+.42,y-.57,zz),(.21,.32,.045),steel)
        rod(20,(cx+.46,y-.72,.74),(cx+.46,y-.72,1.50),.018,steel)
        rod(20,(cx+.46,y-.72,1.50),(cx+.46,y-.48,1.50),.018,steel)
        for dx in (-.26,.26):
            part(20,(cx+dx,y-.86,1.80),(.13,.06,.085),steel)
            part(20,(cx+dx,y-.898,1.80),(.10,.018,.062),reflective)
        # Thin windscreen wiper follows the existing raked front pane.
        def windscreen_point(dx,z):
            front=-.86+(z-cab_bottom)*.09/(cab_top-cab_bottom)
            return Vector((cx+dx,y+front-.012,z))
        wiper_base=windscreen_point(-.16,1.08)
        wiper_tip=windscreen_point(.03,1.48)
        rod(20,wiper_base,wiper_tip,.009,rubber)
        rod(20,windscreen_point(-.07,1.31),windscreen_point(.11,1.64),.009,rubber)
        machine_detail["windscreen_wipers"]+=1
        # Both mirror brackets stay attached to the front cab pillars.
        for side in (-1,1):
            rod(20,(cx+side*.35,y-.74,1.68),(cx+side*.48,y-.74,1.68),.012,steel)
            part(20,(cx+side*.48,y-.74,1.68),(.085,.045,.15),rubber)
            part(20,(cx+side*.48,y-.712,1.68),(.067,.009,.12),chrome)
            machine_detail["cab_mirrors"]+=1
        rod(20,(x-.35,y+.72,1.28),(x-.35,y+.72,1.62),.045,steel)
        rod(20,(x-.35,y+.72,1.62),(x-.35,y+.84,1.66),.045,rubber)
        part(20,(x,y+.99,1.04),(.25,.045,.12),rubber)
        for k in range(3):part(20,(x-.20+k*.20,y+1.00,.91),(.11,.025,.055),reflective)
        sign=1 if x>0 else -1
        pivot=Vector((x-.34*sign,y-.35,1.05))
        elbow=Vector((x-.95*sign,y-1.08,2.36))
        tip=Vector((x-1.82*sign,y-1.72,1.0))
        # Welded box sections deepen near the loaded joint and taper at pins.
        def boom_section(start,end,stations):
            axis=(end-start).normalized()
            across=axis.cross(Vector((0,0,1))).normalized()
            up=across.cross(axis)
            verts=[]
            for t,width,lower,upper in stations:
                center=start.lerp(end,t)
                for lateral,height in ((-width,lower),(width,lower),(width,upper),(-width,upper)):
                    verts.append(tuple(center+across*lateral+up*height))
            faces=[(3,2,1,0)]
            for j in range(len(stations)-1):
                for i in range(4):
                    k=4*j+i;n=4*j+(i+1)%4
                    faces.append((k,n,n+4,k+4))
            faces.append(tuple(range(len(verts)-4,len(verts))))
            finish(mesh(20,"fabricated_boom",verts,faces),paint)
        boom_section(pivot,elbow,[(0,.13,-.10,.10),(.45,.14,-.11,.25),(.78,.12,-.07,.20),(1,.10,-.08,.08)])
        boom_section(elbow,tip,[(0,.12,-.15,.12),(.25,.12,-.17,.10),(1,.085,-.055,.065)])
        for p in (pivot,elbow,tip):rod(20,p+Vector((-.14,0,0)),p+Vector((.14,0,0)),.11,steel)
        h1=pivot+Vector((0,.18,-.22));h2=pivot.lerp(elbow,.64)
        rod(20,h1,h1.lerp(h2,.60),.075,steel);rod(20,h1.lerp(h2,.55),h2,.045,chrome)
        h3=elbow+Vector((0,.14,.12));h4=elbow.lerp(tip,.65)
        rod(20,h3,h3.lerp(h4,.62),.065,steel);rod(20,h3.lerp(h4,.58),h4,.038,chrome)
        # Paired hydraulic lines follow the articulated boom; curved joints.
        for off in (-.09,.09):
            points=[pivot+Vector((off,.11,.11)),pivot.lerp(elbow,.40)+Vector((off,.11,.10)),
                    elbow+Vector((off,.17,.13)),elbow.lerp(tip,.42)+Vector((off,.09,.08)),
                    tip+Vector((off,.07,.07))]
            for aa,bb in zip(points,points[1:]):rod(20,aa,bb,.018,rubber)
            machine_detail["hydraulic_hoses"]+=1
            for a,b in ((points[0],points[1]),(points[-1],points[-2])):
                # Short crimp sleeve seated directly on each hose end.
                rod(20,a,a+(b-a).normalized()*.055,.023,steel)
                machine_detail["hose_ferrules"]+=1
        # Bucket side plates, back and teeth instead of a solid abstract cube.
        bx,by,bz=tip;bw=.55
        profile=[(-.26,.11),(.22,.11),(.34,-.13),(.23,-.27),(-.19,-.24)]
        verts=[(bx+dx,by+yy,bz+zz) for dx in (-bw/2,bw/2) for yy,zz in profile]
        faces=[(0,1,2,3,4),(9,8,7,6,5),(0,5,6,1),(1,6,7,2),(3,8,9,4),(4,9,5,0)]
        finish(mesh(20,"bucket",verts,faces),steel)
        # Exterior wear strips follow the existing rear and lower shell
        # profile; do not obstruct the open bucket mouth.
        for dx in (-.18,0.,.18):
            for a,b in ((profile[3],profile[4]),(profile[4],profile[0])):
                aa=Vector((bx+dx,by+a[0],bz+a[1]))
                bb=Vector((bx+dx,by+b[0],bz+b[1]))
                rib=part(20,(aa+bb)/2,(.055,.026,(bb-aa).length),steel)
                rib.rotation_euler=(bb-aa).to_track_quat("Z","Y").to_euler()
                machine_detail["bucket_reinforcements"]+=1
        for k in range(4):
            xx=bx-.21+k*.14
            verts=[(xx+dx,by+yy,bz+zz) for yy,zz,w in ((.29,-.13,.043),(.43,-.18,.029)) for dx in (-w,w)]
            # Closed tapered tooth with finite thickness.
            verts=verts+[(a,b,c-.045) for a,b,c in verts]
            finish(mesh(20,"bucket_tapered_tooth",verts,[(0,1,3,2),(4,6,7,5),(0,4,5,1),(2,3,7,6),(0,2,6,4),(1,5,7,3)]),steel)
            machine_detail["bucket_teeth"]+=1
    assert machine_detail["cab_mirrors"]==2*machine_detail["machines"]
    assert machine_detail["windscreen_wipers"]==machine_detail["machines"]
    assert machine_detail["hose_ferrules"]==4*machine_detail["machines"]
    assert machine_detail["bucket_reinforcements"]==6*machine_detail["machines"]
    assert machine_detail["track_tread_bars"]==30*machine_detail["machines"]
    # Articulated workers with connected tapered limbs and tailored workwear.
    # Visit-dependent poses and positions; every garment/helmet remains class 19.
    worker_rng=random.Random(seed+917153+visit*401113)
    worker_detail={"count":0,"poses":[],"height_m":[],"reflective_bands":0}
    jacket=textured_finish("workwear_fabric",(.105,.14,.19),145,.90)
    trousers=textured_finish("work_trouser_fabric",(.105,.12,.14),135,.92)
    glove=textured_finish("work_gloves",(.09,.085,.075),125,.91)
    vestcloth=textured_finish("high_visibility_fabric",worker_rng.choice([(.76,.32,.022),(.62,.71,.036)]),115,.82)
    def tapered_limb(a,b,r0,r1,mat,segments=12):
        a,b=Vector(a),Vector(b)
        axis=(b-a).normalized()
        u=axis.cross(Vector((0,0,1)))
        if u.length<1e-5:u=axis.cross(Vector((1,0,0)))
        u.normalize();v=axis.cross(u).normalized()
        vs=[];fs=[]
        for t,r in ((0,r0*.88),(.16,r0),(.72,r1*1.07),(1,r1)):
            for k in range(segments):
                ang=2*math.pi*k/segments
                vs.append(tuple(a.lerp(b,t)+r*(math.cos(ang)*u+math.sin(ang)*v)))
        for j in range(3):
            for k in range(segments):
                n=(k+1)%segments
                fs.append((j*segments+k,j*segments+n,(j+1)*segments+n,(j+1)*segments+k))
        fs.extend([tuple(reversed(range(segments))),tuple(3*segments+k for k in range(segments))])
        ob=finish(mesh(19,"worker_tapered_limb",vs,fs),mat)
        for p in ob.data.polygons:p.use_smooth=len(p.vertices)==4
        return ob
    machine_center=(x,y) if machine_detail["machines"] else None
    worker_positions=[]
    if worker_rng.random()<.92:
        for j in range(worker_rng.randint(1,3)):
            # Exclude trench/branch and avoid clustering on one exact position.
            side=worker_rng.choice([-1,1])
            x=side*worker_rng.uniform(max(1.6,width/2+.7),3.7)
            y=worker_rng.uniform(-4,3.8)
            # Keep people clear of the tracks, cab and one another.
            for attempt in range(12):
                near_machine=machine_center and abs(x-machine_center[0])<1.45 and abs(y-machine_center[1])<1.8
                if not near_machine and all(math.hypot(x-px,y-py)>.58 for px,py in worker_positions):break
                x=-x;y=worker_rng.uniform(-6.,3.8)
            else:continue
            worker_positions.append((x,y))
            heading=worker_rng.uniform(-math.pi,math.pi)
            h=worker_rng.uniform(.91,1.10)
            pose=("standing","walking","inspecting","crouching","signalling")[(seed+visit*2+j)%5]
            worker_detail["count"]+=1;worker_detail["poses"].append(pose)
            worker_detail["height_m"].append(round(1.78*h,4))
            cs,sn=math.cos(heading),math.sin(heading)
            def pt(dx,dy,z):
                return Vector((x+h*(cs*dx-sn*dy),y+h*(sn*dx+cs*dy),h*z))
            hipz,shoulderz,headz,lean=(.91,1.40,1.61,0.)
            if pose=="inspecting":shoulderz,headz,lean=1.30,1.48,-.17
            if pose=="crouching":hipz,shoulderz,headz,lean=.53,1.00,1.20,-.16
            pelvis=pt(0,0,hipz)
            shoulders=pt(0,lean,shoulderz)
            ellipsoid(19,pelvis,(.165*h,.115*h,.12*h),trousers)
            # Torso mesh with tapered waist and broader shoulders, closed ends.
            vs=[];fs=[];n=20
            for t,rx,ry in ((0,.145,.105),(.30,.155,.112),(.80,.205,.125),(1,.18,.108)):
                for k in range(n):
                    a=2*math.pi*k/n
                    vs.append(tuple(pt(rx*math.cos(a),lean*t+ry*math.sin(a),hipz+(shoulderz-hipz)*t)))
            for ring in range(3):
                for k in range(n):
                    q=(k+1)%n
                    fs.append((ring*n+k,ring*n+q,(ring+1)*n+q,(ring+1)*n+k))
            fs.extend([tuple(reversed(range(n))),tuple(3*n+k for k in range(n))])
            torso=finish(mesh(19,"worker_tailored_jacket",vs,fs),vestcloth)
            for p in torso.data.polygons:p.use_smooth=len(p.vertices)==4
            # Reflective bands wrap around torso, matching its silhouette.
            for t in (.23,.70):
                radius_x=.155 if t<.4 else .197
                radius_y=.115 if t<.4 else .125
                vs=[];fs=[]
                for dt in (-.023,.023):
                    for k in range(n):
                        a=2*math.pi*k/n
                        vs.append(tuple(pt((radius_x+.009)*math.cos(a),lean*t+(radius_y+.009)*math.sin(a),hipz+(shoulderz-hipz)*t+dt)))
                for k in range(n):fs.append((k,(k+1)%n,n+(k+1)%n,n+k))
                finish(mesh(19,"worker_reflective_torso_band",vs,fs),reflective)
                worker_detail["reflective_bands"]+=1
            tapered_limb(shoulders,pt(0,lean,headz-.075),.056*h,.049*h,skin)
            ellipsoid(19,pt(0,lean,headz),(.094*h,.104*h,.125*h),skin)
            ellipsoid(19,pt(0,lean-.017,headz+.102),(.126*h,.133*h,.082*h),helmet)
            ellipsoid(19,pt(0,lean-.045,headz+.075),(.145*h,.16*h,.022*h),helmet)
            ellipsoid(19,pt(0,lean-.103,headz-.005),(.023*h,.032*h,.029*h),skin)
            for side2 in (-1,1):
                if pose=="walking":
                    ky=side2*.16;fy=side2*.29;kz=.49
                elif pose=="crouching":
                    ky=-.24;fy=.05;kz=.28
                else:
                    ky=worker_rng.uniform(-.05,.05);fy=worker_rng.uniform(-.09,.09);kz=.45
                hip=pt(side2*.10,0,hipz)
                knee=pt(side2*.105,ky,kz)
                ankle=pt(side2*.12,fy,.105)
                tapered_limb(hip,knee,.091*h,.072*h,trousers)
                ellipsoid(19,knee,(.073*h,.075*h,.076*h),trousers)
                tapered_limb(knee,ankle,.072*h,.051*h,trousers)
                tapered_limb(knee.lerp(ankle,.65),knee.lerp(ankle,.77),.064*h,.061*h,reflective)
                worker_detail["reflective_bands"]+=1
                foot=ellipsoid(19,pt(side2*.12,fy-.065,.073),(.083*h,.155*h,.069*h),black)
                foot.rotation_euler.z=heading
                sole=part(19,pt(side2*.12,fy-.065,.027),(.15*h,.27*h,.038*h),rubber)
                sole.rotation_euler.z=heading
                shoulder=pt(side2*.18,lean,shoulderz-.03)
                if pose=="signalling" and side2==1:
                    elbow=pt(.42,lean,shoulderz+.07);hand=pt(.64,lean-.04,shoulderz+.28)
                elif pose in ("inspecting","crouching"):
                    elbow=pt(side2*.26,lean-.12,shoulderz-.24)
                    hand=pt(side2*.16,lean-.32,shoulderz-.35)
                elif pose=="walking":
                    elbow=pt(side2*.235,lean-side2*.13,shoulderz-.24)
                    hand=pt(side2*.23,lean-side2*.22,shoulderz-.48)
                else:
                    elbow=pt(side2*.24,lean-.025,shoulderz-.26)
                    hand=pt(side2*.25,lean-.04,shoulderz-.50)
                tapered_limb(shoulder,elbow,.068*h,.053*h,jacket)
                ellipsoid(19,elbow,(.054*h,.054*h,.057*h),jacket)
                tapered_limb(elbow,hand,.053*h,.034*h,jacket)
                ellipsoid(19,hand,(.044*h,.046*h,.063*h),glove)
    for j in range(5):
        x=mr.choice([-1,1])*mr.uniform(1.1,3.7);y=mr.uniform(-4,7)
        kind=j%4
        if kind==0:
            # Pallet and stacked pipe segments.
            for k in range(3):part(21,(x-.30+k*.30,y,.045),(.13,.70,.09),wood)
            for k in range(5):part(21,(x,y-.30+k*.15,.12),(.85,.09,.06),wood)
            for k in range(3):rod(21,(x-.24+k*.24,y-.48,.26),(x-.24+k*.24,y+.48,.26),.09,steel)
        elif kind==1:
            part(21,(x,y,.035),(.35,.35,.07),rubber)
            bpy.ops.mesh.primitive_cone_add(vertices=24,radius1=.145,radius2=.035,depth=.46,location=(x,y,.30))
            finish(tag(bpy.context.object,21),vest)
            bpy.ops.mesh.primitive_cone_add(vertices=24,radius1=.105,radius2=.075,depth=.12,location=(x,y,.31))
            finish(tag(bpy.context.object,21),reflective)
        elif kind==2:
            rod(21,(x,y,.09),(x+.65,y+.53,.10),.023,wood)
            blade=part(21,(x-.09,y-.075,.06),(.24,.18,.025),steel)
            blade.rotation_euler.z=.68
        else:
            part(21,(x,y,.18),(.43,.32,.30),paint)
            part(21,(x,y,.35),(.46,.35,.05),rubber)
            rod(21,(x-.10,y,.40),(x+.10,y,.40),.018,steel)
    # Mobile traffic and temporary roadwork equipment. Independent visit RNG:
    # these objects must never enter the stable reference classes.
    traffic_rng=random.Random(seed+621041+visit*702043)
    traffic_detail={"vehicles":0,"cars":0,"vans":0,"wheels":0,"barriers":0,"signs":0,"vehicle_positions":[]}
    traffic_paints=[plain("traffic_paint_"+str(i),c,.32) for i,c in enumerate(
        [(.12,.15,.18),(.52,.55,.57),(.64,.62,.56),(.15,.035,.025),(.045,.11,.21)])]
    for m in traffic_paints:
        m.node_tree.nodes.get("Principled BSDF").inputs["Metallic"].default_value=.32
    lamp_white=plain("vehicle_lamp_white",(.73,.73,.68),.22)
    lamp_red=plain("vehicle_lamp_red",(.48,.025,.02),.26)
    barrier_white=textured_finish("barrier_white",(.78,.76,.69),75)
    barrier_red=textured_finish("barrier_red",(.61,.065,.035),65)
    sign_blue=plain("temporary_sign_blue",(.025,.16,.50),.45)
    # A continuous cross-section mesh gives a distinct bonnet/cabin profile.
    def vehicle(x,y,van,reverse,mat):
        length=4.8 if van else 4.25
        width_v=1.86 if van else 1.77
        roof=2.08 if van else 1.43
        direction=-1 if reverse else 1
        def pos(a,b,c):return (x+a,y+direction*b,c)
        def panel(a,b,c,size,material):return part(20,pos(a,b,c),size,material)
        def body_sections(sections,material,name):
            vs=[];fs=[]
            for yy,w,zlo,zhi in sections:
                vs.extend([pos(-w*.86,yy,zlo),pos(w*.86,yy,zlo),pos(w,yy,zlo+.10),
                           pos(w*.92,yy,zhi),pos(-w*.92,yy,zhi),pos(-w,yy,zlo+.10)])
            for j in range(len(sections)-1):
                for k in range(6):
                    n=(k+1)%6
                    fs.append((j*6+k,j*6+n,(j+1)*6+n,(j+1)*6+k))
            fs.extend([tuple(reversed(range(6))),tuple((len(sections)-1)*6+k for k in range(6))])
            if reverse:fs=[tuple(reversed(face)) for face in fs]
            ob=finish(mesh(20,name,vs,fs),material)
            bevel=ob.modifiers.new("rounded body edges","BEVEL")
            bevel.width=.035;bevel.segments=2
            ob.modifiers.new("panel normals","WEIGHTED_NORMAL")
            return ob
        half=length/2;w=width_v/2
        body_sections([(-half,w*.87,.32,.76),(-half+.34,w,.31,.89),
                       (half-.30,w,.31,.91),(half,w*.85,.35,.72)],mat,"vehicle_lower_body")
        # Black glazing, body pillars and roof are independent surfaces.
        cabfront=-half+.90;cabrear=half-(.23 if van else .87)
        body_sections([(cabfront,w*.79,.85,1.05),(cabfront+.45,w*.82,.86,roof-.09),
                       (cabrear-.28,w*.82,.86,roof-.09),(cabrear,w*.78,.86,1.05)],
                       cabglass,"vehicle_cabin_glazing")
        panel(0,(cabfront+cabrear)/2,roof-.06,(width_v*.85,cabrear-cabfront-.36,.12),mat)
        for side in (-1,1):
            for yy in (cabfront+.45,(cabfront+cabrear)/2,cabrear-.28):
                panel(side*w*.83,yy,(roof+.91)/2,(.075,.105,roof-.91),mat)
            if van:
                panel(side*w*.85,.67,1.48,(.075,1.65,.86),mat)
            panel(side*w*.98,.02,.78,(.055,.16,.055),steel)
            panel(side*(w+.085),cabfront+.23,1.03,(.20,.17,.13),rubber)
            for yy in (-half+.80,half-.83):
                # Wheels run across the x axis; hubcaps and rubber tread.
                a=pos(side*(w-.18),yy,.32);b=pos(side*(w+.04),yy,.32)
                rod(20,a,b,.30,rubber)
                rod(20,pos(side*(w+.045),yy,.32),pos(side*(w+.06),yy,.32),.18,steel)
                rod(20,pos(side*(w+.065),yy,.32),pos(side*(w+.075),yy,.32),.07,chrome)
                traffic_detail["wheels"]+=1
            panel(side*w*.64,-half-.012,.69,(.30,.045,.13),lamp_white)
            panel(side*w*.66,half+.012,.69,(.27,.045,.15),lamp_red)
        for yy in (-half,half):
            panel(0,yy,.40,(width_v*.90,.12,.15),rubber)
            panel(0,yy+math.copysign(.07,yy),.59,(.32,.022,.09),lamp_white)
        traffic_detail["vehicles"]+=1
        traffic_detail["vans" if van else "cars"]+=1
        traffic_detail["vehicle_positions"].append([round(x,3),round(y,3)])
    # Keep parked traffic on the straight, wide road shoulders away from the
    # excavator (y=-1..5) and the side branch at y=4.5..5.4.
    for j in range(2):
        if traffic_rng.random()<.78:
            side=1 if (j+visit)%2 else -1
            y=(-9.0 if j==0 else 9.0)+traffic_rng.uniform(-.28,.28)
            vehicle(side*3.48,y,(seed+j+visit)%3==0,traffic_rng.random()<.5,traffic_rng.choice(traffic_paints))
    def barrier(x,y):
        for dy in (-.64,.64):
            part(21,(x,y+dy,.065),(.46,.22,.13),rubber)
            part(21,(x,y+dy,.54),(.065,.065,1.0),barrier_white)
        part(21,(x,y,.78),(.10,1.45,.22),barrier_white)
        part(21,(x,y,.37),(.075,1.45,.12),barrier_white)
        for i in range(4):
            part(21,(x,y-.53+i*.35,.78),(.104,.19,.215),barrier_red)
        traffic_detail["barriers"]+=1
    for j in range(4):
        side=1 if (j+visit)%2 else -1
        y=-5.4+j*2.7+traffic_rng.uniform(-.16,.16)
        barrier(side*(width/2+.63),y)
    # Temporary freestanding sign. Geometric glyph, not a copied road sign.
    for side in (-1,1):
        x=side*1.83;y=-6.5+traffic_rng.uniform(-.25,.25)
        part(21,(x,y,.055),(.52,.44,.11),rubber)
        rod(21,(x,y,.08),(x,y,1.22),.028,steel)
        vs=[(x-.25,y,1.08),(x+.25,y,1.08),(x,y,1.55)]
        finish(mesh(21,"temporary_warning_sign",vs,[(0,1,2)]),barrier_red)
        inner=[(x-.19,y-.006,1.12),(x+.19,y-.006,1.12),(x,y-.006,1.48)]
        finish(mesh(21,"temporary_warning_sign_inner",inner,[(0,1,2)]),barrier_white)
        part(21,(x,y-.015,1.27),(.045,.022,.16),rubber)
        traffic_detail["signs"]+=1
    # Extended surroundings prevent an artificial empty horizon. Keep geometry
    # outside the work zone, and identical for both visits of a site.
    season=("leafy","late_summer","autumn","bare")[seed%4]
    turf_colors={"leafy":(.08,.14,.037),"late_summer":(.19,.18,.065),
                 "autumn":(.15,.128,.052),"bare":(.12,.106,.066)}
    grass=textured_finish("uneven_turf",turf_colors[season],48,.92)
    bark=plain("tree_bark",(.105,.068,.035))
    leafmats=[plain("leaf_%d"%i,c) for i,c in enumerate(
        [(.09,.18,.025),(.15,.26,.045),(.20,.29,.07),(.045,.13,.025)])]
    def terrain(x0,x1,y0,y1):
        # Continuous garden relief, flat at road/sidewalk interfaces.
        nx,ny=18,24
        verts=[]
        for iy in range(ny+1):
            y=y0+(y1-y0)*iy/ny
            for ix in range(nx+1):
                x=x0+(x1-x0)*ix/nx
                edge=min(ix,nx-ix,iy,ny-iy)
                amp=min(1.,edge/3)*.10
                z=-.025+amp*(.55*math.sin(x*.77+y*.18)+.30*math.cos(y*.81-x*.31))
                verts.append((x,y,z))
        faces=[]
        for iy in range(ny):
            for ix in range(nx):
                a=iy*(nx+1)+ix
                faces.append((a,a+1,a+nx+2,a+nx+1))
        ob=finish(mesh(22,"garden_terrain",verts,faces),grass)
        for poly in ob.data.polygons:poly.use_smooth=True
    # Extend both approaches; a reverse phone view used to look off the set.
    # Split the outer terrain at the side road so asphalt has no grass overlay.
    junction_context=context in ("residential","industrial","narrow_street")
    for direction in (-1,1):
        for y0,y1 in ((12,27),(27,34),(34,145)):
            lo,hi=sorted((direction*y0,direction*y1))
            for side in (-1,1):
                x0,x1=sorted((side*road_half,side*145))
                if junction_context and y0==27 and side==1 and direction==1:
                    finish(box(4,((x0+x1)/2,(lo+hi)/2,-.045),(x1-x0,hi-lo,.09)),mats[4])
                else:terrain(x0,x1,lo,hi)
        finish(box(road_label,(0,direction*78.5,-.05),(2*road_half,133,.10)),mats[road_label])
    context_detail["side_road"]=junction_context
    # Far undulations interrupt the ruler-straight skyline in both directions.
    for sign in (-1,1):
        verts=[]
        for j in range(65):
            x=-160+j*5
            z=(2.6+1.6*math.sin(.055*x+seed)+.8*math.cos(.12*x))*min(1.,max(0.,(abs(x)-road_half)/20.))-.35
            verts.extend([(x,sign*68,-.3),(x,sign*84,z),(x,sign*96,-.3)])
        faces=[(3*j+k,3*j+k+1,3*j+k+4,3*j+k+3) for j in range(64) for k in (0,1)]
        ob=finish(mesh(22,"distant_verge",verts,faces),grass)
        for poly in ob.data.polygons:poly.use_smooth=True
    if context=="open_field":
        for side in (-1,1):
            for j in range(12):
                x=side*(8.+j*.72)
                finish(box(8,(x,10,.035),(.26,62,.045)),mats[8])
                context_detail["field_rows"]+=1
    if context=="rural_road":
        for side in (-1,1):
            for y in (-10,-2,6,14,22,30):
                x=side*(road_half+.65)
                finish(box(2,(x,y,.50),(.095,.12,1.)),frames)
                finish(box(2,(x,y,.79),(.101,.125,.23)),plinth)
                context_detail["roadside_posts"]+=1
    if context=="industrial":
        hallmat=textured_finish("industrial_corrugated_metal",(.32,.35,.37),100,.58)
        for side in (-1,1):
            x=side*12.5
            for y in (-5,13):
                finish(box(1,(x,y,3.8),(9.,15.,7.6)),hallmat)
                finish(box(1,(x,y,7.72),(9.3,15.3,.24)),roofgrey)
                front=side*7.95
                for j in range(30):
                    finish(box(1,(front,y-7.2+j*.49,4.1),(.12,.06,6.6)),gutter)
                for off in (-3.7,3.7):
                    finish(box(2,(front-side*.11,y+off,1.8),(.20,3.2,3.6)),plinth)
                    for k in range(12):
                        finish(box(2,(front-side*.23,y+off,.19+k*.29),(.045,3.05,.08)),gutter)
                context_detail["industrial_halls"]+=1
    # V57: independently seeded site-specific boundary architecture.
    # No new draws from the environment, utility or visit-dependent RNGs.
    boundary_rng=random.Random(seed+901473)
    for sign in (-1,1):
        terrain(road_half,19,-12,12) if sign>0 else terrain(-19,-road_half,-12,12)
        for j in range(0 if rural or context=="industrial" else 3):
            y=env.uniform(14,32);x=sign*env.uniform(7.5,15)
            w=env.uniform(3.8,5.5);l=env.uniform(4.5,6.7);h=env.uniform(3.6,6.3)
            finish(box(1,(x,y,h/2),(w,l,h)),env.choice(facades))
            roofverts=[(x-w/2-.15,y-l/2,h),(x+w/2+.15,y-l/2,h),(x,y-l/2,h+1.3),
                       (x-w/2-.15,y+l/2,h),(x+w/2+.15,y+l/2,h),(x,y+l/2,h+1.3)]
            finish(mesh(1,"distant_roof",roofverts,[(0,2,1),(3,4,5),(0,3,5,2),(2,5,4,1),(0,1,4,3)]),darkroof)
            for dx in (-.25,.25):
                for z in (1.5,3.0):
                    finish(box(2,(x+dx*w,y-l/2-.035,z),(.78,.075,1.05)),frames)
                    finish(box(2,(x+dx*w,y-l/2-.084,z),(.60,.024,.85)),glass)
        # Garden fences and pillars, set beyond the sidewalks.
        if not rural:
            fence_x=max(road_half+.3,7.18)
            for j in range(13):
                y=-12+j*2
                finish(box(2,(sign*fence_x,y,.56),(.13,.13,1.12)),plinth)
                context_detail["fixed_fence_posts"]+=1
            style=boundary_rng.choice(("open_rail","vertical_picket","masonry_plinth")) if context!="industrial" else "steel_panel"
            context_detail["fence_styles"].append(style)
            # One batched mesh per bay, preserving stable component identities
            # while avoiding hundreds of individual Blender objects.
            for bay in range(12):
                center=-11+bay*2
                reference_group=f"fence:{sign}:{bay}"
                for z in (.32,.78):
                    finish(box(2,(sign*fence_x,center,z),(.075,1.87,.095)),frames)
                if style=="open_rail":continue
                verts=[];faces=[]
                def infill_block(y,z,dx,dy,dz):
                    start=len(verts)
                    verts.extend((sign*fence_x+sx*dx/2,y+sy*dy/2,z+sz*dz/2)
                                 for sz in (-1,1) for sy in (-1,1) for sx in (-1,1))
                    faces.extend(tuple(start+k for k in face) for face in
                                 ((0,2,3,1),(4,5,7,6),(0,1,5,4),(2,6,7,3),(0,4,6,2),(1,3,7,5)))
                    context_detail["fence_infill_parts"]+=1
                if style=="masonry_plinth":
                    infill_block(center,.15,.22,1.84,.30)
                    mat=plinth
                else:
                    count=boundary_rng.randint(9,12) if style=="vertical_picket" else 14
                    pitch=1.76/count
                    for k in range(count):
                        h=boundary_rng.uniform(.77,.94) if style=="vertical_picket" else .91
                        infill_block(center-.88+(k+.5)*pitch,h/2,.045,.045 if style=="steel_panel" else .075,h)
                    mat=gutter if style=="steel_panel" else frames
                finish(mesh(2,"fence_infill_"+style,verts,faces),mat)
                context_detail["fence_infill_panels"]+=1
            reference_group=None
    assert context_detail["fence_infill_panels"]<=24
    assert context_detail["fence_infill_parts"]>=context_detail["fence_infill_panels"]
    # Seasonal, porous tree crowns with real branch and leaf geometry.
    # No imported assets and no opaque spherical foliage proxies.
    botany=random.Random(seed+810571)
    bark=textured_finish("rough_tree_bark",(.105,.068,.035),32)
    if season=="autumn":
        leafmats=[plain("autumn_%d"%i,c) for i,c in enumerate(
            [(.36,.14,.025),(.52,.28,.035),(.24,.23,.055),(.12,.19,.035)])]
    elif season=="late_summer":
        leafmats=[plain("summer_%d"%i,c) for i,c in enumerate(
            [(.12,.20,.035),(.18,.26,.055),(.27,.29,.085),(.065,.13,.025)])]
    for foliage in leafmats:
        nodes=foliage.node_tree.nodes;links=foliage.node_tree.links
        front=nodes.get("Principled BSDF")
        back=nodes.new("ShaderNodeBsdfTranslucent")
        back.inputs["Color"].default_value=front.inputs["Base Color"].default_value
        scatter=nodes.new("ShaderNodeMixShader")
        scatter.inputs[0].default_value=.23
        links.new(front.outputs[0],scatter.inputs[1]);links.new(back.outputs[0],scatter.inputs[2])
        links.new(scatter.outputs[0],nodes.get("Material Output").inputs["Surface"])
    # Batch thousands of leaf surfaces into four meshes to keep CPU cost bounded.
    leafverts=[[] for _ in leafmats];leaffaces=[[] for _ in leafmats]
    woodverts=[];woodfaces=[]
    def tapered_branch(a,b,r0,r1,sides=7):
        a,b=Vector(a),Vector(b)
        axis=(b-a).normalized()
        u=axis.cross(Vector((0,0,1)))
        if u.length<1e-5:u=axis.cross(Vector((1,0,0)))
        u.normalize();v=axis.cross(u).normalized()
        offset=len(woodverts)
        for p,r in ((a,r0),(b,r1)):
            for k in range(sides):
                t=2*math.pi*k/sides
                woodverts.append(tuple(p+r*(math.cos(t)*u+math.sin(t)*v)))
        for k in range(sides):
            n=(k+1)%sides
            woodfaces.append((offset+k,offset+n,offset+sides+n,offset+sides+k))
        woodfaces.extend([tuple(offset+k for k in reversed(range(sides))),
                          tuple(offset+sides+k for k in range(sides))])
    def leaf(center,length,width,material):
        center=Vector(center)
        phi=botany.uniform(0,2*math.pi)
        tilt=botany.uniform(-1.1,1.1)
        u=Vector((math.cos(phi)*math.cos(tilt),math.sin(phi)*math.cos(tilt),math.sin(tilt)))
        v=Vector((-math.sin(phi),math.cos(phi),0))
        n=u.cross(v)
        q=leafverts[material];f=leaffaces[material];k=len(q)
        q.extend([tuple(center-u*length*.5),tuple(center-v*width*.5),
                  tuple(center+u*length*.5),tuple(center+v*width*.5),
                  tuple(center+n*width*.12)])
        f.extend([(k,k+1,k+4),(k+1,k+2,k+4),(k+2,k+3,k+4),(k+3,k,k+4)])
    def cluster(p,radius,count):
        for _ in range(count):
            angle=botany.uniform(0,2*math.pi);z=botany.uniform(-1,1)
            rr=radius*botany.random()**(1/3);h=math.sqrt(max(0.,1-z*z))
            pos=Vector(p)+Vector((rr*h*math.cos(angle),rr*h*math.sin(angle),rr*z*.8))
            leaf(pos,botany.uniform(.075,.16),botany.uniform(.035,.085),botany.randrange(len(leafmats)))
    background_parts=[]
    for j in range(9):
        x=botany.choice([-1,1])*botany.uniform(8.0,12.5)
        y=botany.uniform(-10,30)
        height=botany.uniform(3.2,6.2)
        radius=botany.uniform(.095,.18)
        origin=Vector((x,y,-.09))
        lean=Vector((botany.uniform(-.35,.35),botany.uniform(-.35,.35),0))
        trunk=[origin+lean*(k/4)+Vector((0,0,height*k/4)) for k in range(5)]
        for k in range(4):
            tapered_branch(trunk[k],trunk[k+1],radius*(1-.22*k),radius*(.78-.22*k))
        for k in range(11):
            angle=k*2.39996+botany.uniform(-.35,.35)
            level=botany.uniform(.38,.84)
            start=origin+lean*level+Vector((0,0,height*level))
            spread=height*botany.uniform(.17,.30)*(1.12-.45*level)
            end=start+Vector((math.cos(angle)*spread,math.sin(angle)*spread,height*botany.uniform(.12,.26)))
            mid=start.lerp(end,.53)+Vector((0,0,.12))
            tapered_branch(start,mid,radius*.32,radius*.18)
            tapered_branch(mid,end,radius*.18,.009)
            for m in range(5):
                theta=angle+botany.uniform(-1.3,1.3)
                base=mid.lerp(end,botany.uniform(.1,.95))
                length=height*botany.uniform(.07,.14)
                tip=base+Vector((math.cos(theta)*length,math.sin(theta)*length,botany.uniform(.10,.45)))
                tapered_branch(base,tip,.012,.003,5)
                count=0 if season=="bare" else (42 if season=="autumn" else 58)
                if count:
                    # Leaves follow the twig as well as its tip. Vary density
                    # along the shoot so the crown reads as connected foliage.
                    cluster(tip,height*botany.uniform(.045,.085),count)
                    cluster(base.lerp(tip,.53),height*.043,count//2)
        if season!="bare":cluster(trunk[-1],height*.12,110)
        if j==0:
            for coords,polygons,mat in [(woodverts,woodfaces,bark),*zip(leafverts,leaffaces,leafmats)]:
                if not coords:continue
                data=bpy.data.meshes.new("tree_species")
                data.from_pydata([tuple(Vector(v)-origin) for v in coords],[],polygons)
                data.update();data.materials.append(mat);background_parts.append(data)
    # Hedges consist of leaf clouds and thin visible stems, not solid ellipsoids.
    for j in range(18):
        y=-10+j*1.25+botany.uniform(-.22,.22)
        p=Vector((7.7,y,.48))
        if season!="bare":
            for k in range(5):
                q=p+Vector((botany.uniform(-.22,.22),botany.uniform(-.46,.46),botany.uniform(-.20,.22)))
                cluster(q,.29,70)
        else:
            for k in range(7):
                q=p+Vector((botany.uniform(-.25,.25),botany.uniform(-.48,.48),botany.uniform(-.18,.24)))
                tapered_branch(p-Vector((0,0,.48)),q,.012,.004,5)
    finish(mesh(22,"tapered_tree_branches",woodverts,woodfaces),bark)
    # Grass is separate from foliage, with narrow curved blades and patchy density.
    grassverts=[];grassfaces=[]
    for j in range(1800):
        x=botany.choice([-1,1])*botany.uniform(7.4,9.5);y=botany.uniform(-11,11)
        if math.sin(y*1.9+x*3.1)<-.6:continue
        angle=botany.uniform(0,2*math.pi);w=botany.uniform(.004,.012)
        h=botany.uniform(.055,.19);dx=math.cos(angle)*w;dy=math.sin(angle)*w
        z=-.025+.04*math.sin(x*.77+y*.18)
        k=len(grassverts)
        grassverts.extend([(x-dx,y-dy,z),(x+dx,y+dy,z),
                           (x+dy*2+dx*.5,y-dx*2+dy*.5,z+h*.60),
                           (x+dy*2-dx*.5,y-dx*2-dy*.5,z+h*.60),
                           (x+dy*5,y-dx*5,z+h)])
        grassfaces.extend([(k,k+1,k+2,k+3),(k+3,k+2,k+4)])
    finish(mesh(22,"patchy_grass_blades",grassverts,grassfaces),grass)
    for i,verts in enumerate(leafverts):
        if verts:finish(mesh(22,"individual_leaves_%d"%i,verts,leaffaces[i]),leafmats[i])
    # Reuse branch and leaf meshes for background trees. Instancing keeps
    # a distant hedgerow from becoming either a flat horizon or a solid blob.
    grove_rng=random.Random(seed+119651)
    for index in range(22):
        sign=(-1,1)[index%2]
        x=sign*grove_rng.uniform(12.,55.);y=grove_rng.choice((-1,1))*grove_rng.uniform(34.,72.)
        if junction_context and y>24 and y<37:continue
        origin=Vector((x,y,-.04))
        scale=grove_rng.uniform(.66,1.35)
        # Branches and each leaf material share the same transform.
        for proto in background_parts:
            ob=bpy.data.objects.new("distant_"+proto.name,proto)
            bpy.context.collection.objects.link(ob)
            ob.location=origin;ob.scale=(scale,scale,scale)
            ob.rotation_euler.z=index*2.39996;ob["semantic_id"]=22
    # Record physical season for validation and visual review.
    scene=bpy.context.scene
    scene.render.engine="CYCLES";scene.cycles.device="CPU";scene.cycles.samples=48
    scene.cycles.seed=seed;scene.cycles.use_denoising=bool(getattr(_cycles,"with_openimagedenoise",False))
    scene.cycles.use_adaptive_sampling=True
    scene.cycles.adaptive_threshold=.035
    scene.cycles.max_bounces=8
    scene.cycles.diffuse_bounces=4
    scene.cycles.glossy_bounces=4
    scene.cycles.transparent_max_bounces=4
    scene.render.resolution_x=SIZE;scene.render.resolution_y=SIZE;scene.render.resolution_percentage=100
    scene.render.image_settings.file_format="PNG";scene.render.image_settings.color_mode="RGB"
    scene.render.image_settings.color_depth="8";scene.render.film_transparent=False
    # AgX preserves highlight detail and avoids clipping saturated materials.
    scene.view_settings.view_transform="AgX"
    scene.view_settings.look="None" if weather=="dusk" else "AgX - Medium High Contrast"
    scene.view_settings.gamma=1.
    illumination=random.Random(seed+610129+visit*100037)
    azimuth=illumination.uniform(0,2*math.pi)
    elevation=math.radians(illumination.uniform(18,65) if weather=="clear"
        else illumination.uniform(3,10) if weather=="dusk" else illumination.uniform(20,65))
    sun_direction=Vector((math.cos(elevation)*math.cos(azimuth),
                          math.cos(elevation)*math.sin(azimuth),math.sin(elevation)))
    bpy.ops.object.light_add(type="SUN",location=(0,0,10))
    light=bpy.context.object
    light.rotation_euler=(-sun_direction).to_track_quat("-Z","Y").to_euler()
    # Angular size controls shadow softness. Diffuse sky remains the main
    # source on overcast days; no inconsistent second directional sun.
    if weather=="clear":
        light.data.energy=illumination.uniform(2.0,3.8)
        light.data.angle=math.radians(illumination.uniform(.53,2.0))
        light.data.color=(1.,.94,.83)
        exposure=illumination.uniform(-.35,.20)
        sky_strength=illumination.uniform(.50,.80)
    elif weather=="dusk":
        light.data.energy=illumination.uniform(.35,.85)
        light.data.angle=math.radians(illumination.uniform(1,4))
        light.data.color=(1.,.66,.40)
        exposure=illumination.uniform(.55,1.0)
        sky_strength=illumination.uniform(.45,.65)
    else:
        light.data.energy=illumination.uniform(.04,.18)
        light.data.angle=math.radians(illumination.uniform(18,32))
        light.data.color=(.86,.92,1.)
        exposure=illumination.uniform(-.15,.35)
        sky_strength=illumination.uniform(.70,1.05)
    # V56: apply the exact tested V52 daylight variant before rendering.
    # The directional sun, exposure and geometry remain unchanged.
    original_sky_strength=sky_strength
    if lighting_profile=="diffuse_v52":
        sky_strength*=1.15 if weather=="clear" else 1.35
        scene.view_settings.look="AgX - Medium Low Contrast"
    scene.view_settings.exposure=exposure
    scene.world.use_nodes=True
    nodes=scene.world.node_tree.nodes;links=scene.world.node_tree.links
    for n in list(nodes):
        if n.type not in ("BACKGROUND","OUTPUT_WORLD"):nodes.remove(n)
    bg=nodes.get("Background")
    bg.inputs[1].default_value=sky_strength
    tex=nodes.new("ShaderNodeTexCoord")
    separate=nodes.new("ShaderNodeSeparateXYZ")
    links.new(tex.outputs["Normal"],separate.inputs[0])
    # Original procedural sky with an elevation gradient and multi-scale
    # clouds; avoid using photographic HDRIs with unclear training rights.
    sky=nodes.new("ShaderNodeValToRGB")
    if weather=="clear":
        horizon=(.76,.86,1.,1);zenith=(.19,.40,.82,1);cloud_color=(.86,.89,.92,1)
        cloud_low,cloud_high=.53,.76
    elif weather=="dusk":
        horizon=(.76,.55,.44,1);zenith=(.10,.19,.38,1);cloud_color=(.42,.39,.43,1)
        cloud_low,cloud_high=.44,.72
    else:
        horizon=(.74,.77,.81,1);zenith=(.43,.49,.59,1);cloud_color=(.70,.73,.77,1)
        cloud_low,cloud_high=.29,.57
    sky.color_ramp.elements[0].position=0.
    sky.color_ramp.elements[1].position=.9
    sky.color_ramp.elements[0].color=horizon
    sky.color_ramp.elements[1].color=zenith
    links.new(separate.outputs["Z"],sky.inputs[0])
    cloud=nodes.new("ShaderNodeTexNoise")
    cloud.inputs["Scale"].default_value=illumination.uniform(3,7)
    cloud.inputs["Detail"].default_value=5.
    cloud.inputs["Roughness"].default_value=.65
    links.new(tex.outputs["Normal"],cloud.inputs["Vector"])
    cloud_mask=nodes.new("ShaderNodeValToRGB")
    cloud_mask.color_ramp.elements[0].position=cloud_low
    cloud_mask.color_ramp.elements[1].position=cloud_high
    links.new(cloud.outputs["Fac"],cloud_mask.inputs[0])
    mix=nodes.new("ShaderNodeMixRGB");mix.blend_type="MIX"
    links.new(cloud_mask.outputs["Color"],mix.inputs[0])
    links.new(sky.outputs["Color"],mix.inputs[1]);mix.inputs[2].default_value=cloud_color
    # Directional atmospheric glow matches the actual sun vector; use the
    # same procedural sky for reflections, ambient illumination and camera.
    dot=nodes.new("ShaderNodeVectorMath");dot.operation="DOT_PRODUCT"
    links.new(tex.outputs["Normal"],dot.inputs[0])
    dot.inputs[1].default_value=tuple(sun_direction)
    glow=nodes.new("ShaderNodeMapRange")
    glow.inputs["From Min"].default_value=.86 if weather=="clear" else .91
    glow.inputs["From Max"].default_value=1.
    glow.inputs["To Min"].default_value=0.
    glow.inputs["To Max"].default_value=.44 if weather=="clear" else .24 if weather=="dusk" else .05
    glow.clamp=True
    links.new(dot.outputs["Value"],glow.inputs["Value"])
    sunmix=nodes.new("ShaderNodeMixRGB");sunmix.blend_type="ADD"
    links.new(glow.outputs["Result"],sunmix.inputs[0])
    links.new(mix.outputs[0],sunmix.inputs[1])
    sunmix.inputs[2].default_value=(*light.data.color,1)
    links.new(sunmix.outputs[0],bg.inputs[0])
    atmospheric_model="procedural_gradient"
    if weather=="clear":
        # Blender 4.x names the physical sky NISHITA; newer versions split
        # it into scattering modes. Keep the procedural sky as a safe fallback.
        # Consume the same random draw on every version to preserve scene seeds.
        dust_density=illumination.uniform(.45,1.15)
        daylight=nodes.new("ShaderNodeTexSky")
        supported={item.identifier for item in daylight.bl_rna.properties["sky_type"].enum_items}
        preferred=next((k for k in ("NISHITA","MULTIPLE_SCATTERING","SINGLE_SCATTERING") if k in supported),None)
        required=("sun_disc","sun_elevation","sun_rotation","dust_density")
        if preferred is not None and all(hasattr(daylight,k) for k in required):
            daylight.sky_type=preferred
            daylight.sun_disc=False
            daylight.sun_elevation=elevation
            daylight.sun_rotation=azimuth
            daylight.dust_density=dust_density
            sky_gain=nodes.new("ShaderNodeVectorMath");sky_gain.operation="SCALE"
            sky_gain.inputs["Scale"].default_value=.24
            links.new(daylight.outputs["Color"],sky_gain.inputs[0])
            links.new(sky_gain.outputs["Vector"],mix.inputs[1])
            atmospheric_model=preferred
        else:nodes.remove(daylight)
    # Wet material variation: roughness and dielectric coat depend on broad
    # puddle-like moisture patches, not an unrealistic uniformly glossy road.
    wet_materials=0
    if weather=="wet":
        for i in (4,5,6,7,8,9,10,11,18):
            nd=mats[i].node_tree.nodes;lk=mats[i].node_tree.links
            bs=nd.get("Principled BSDF")
            pos=nd.new("ShaderNodeNewGeometry").outputs["Position"]
            moisture=nd.new("ShaderNodeTexNoise")
            moisture.inputs["Scale"].default_value=.85
            moisture.inputs["Detail"].default_value=2.0
            lk.new(pos,moisture.inputs["Vector"])
            wet=nd.new("ShaderNodeMapRange")
            wet.inputs["From Min"].default_value=.38
            wet.inputs["From Max"].default_value=.70
            wet.inputs["To Min"].default_value=.12 if i in (4,5,18) else .28
            wet.inputs["To Max"].default_value=.68
            wet.clamp=True
            lk.new(moisture.outputs["Fac"],wet.inputs["Value"])
            lk.new(wet.outputs["Result"],bs.inputs["Roughness"])
            if "Coat Weight" in bs.inputs and i in (4,5,18):
                bs.inputs["Coat Weight"].default_value=.19
                bs.inputs["Coat Roughness"].default_value=.23
            wet_materials+=1
    # Metadata describes actual render settings, not measured site conditions.
    scene["lighting_metadata"]=json.dumps({"sun_elevation_deg":math.degrees(elevation),
        "sun_azimuth_deg":math.degrees(azimuth),"sun_direction":list(sun_direction),
        "direct_energy":light.data.energy,"sun_angle_deg":math.degrees(light.data.angle),
        "sky_strength":sky_strength,"original_sky_strength":original_sky_strength,
        "lighting_profile":lighting_profile,"tonal_look":scene.view_settings.look,
        "exposure_ev":exposure,"view_transform":"AgX",
        "cycles_samples":48,"adaptive_threshold":.035,"directional_sky_glow":True,
        "wet_materials":wet_materials,"atmospheric_sky_model":atmospheric_model,"phone_isp":"percentile_metering_highlight_shoulder_signal_noise","normal_clean_meter":"central_p55_bounded_monotonic_gain"})
    # Select among physically plausible phone viewpoints using actual scene
    # visibility rather than a fixed street perspective. No model predictions
    # are used to choose or label a frame.
    bpy.ops.object.camera_add(location=(0,-8,1.6))
    cam=bpy.context.object;scene.camera=cam;cam.data.clip_end=250.
    def camera_score():
        corners=cam.data.view_frame(scene=scene)
        lo_x=min(v.x for v in corners);hi_x=max(v.x for v in corners)
        lo_y=min(v.y for v in corners);hi_y=max(v.y for v in corners)
        transform=cam.matrix_world;origin=transform.translation.copy()
        rotation=transform.to_3x3();deps=bpy.context.evaluated_depsgraph_get()
        n=15;counts={};near=0
        for iy in range(n):
            for ix in range(n):
                xx=lo_x+(ix+.5)*(hi_x-lo_x)/n
                yy=hi_y-(iy+.5)*(hi_y-lo_y)/n
                direction=(rotation@Vector((xx,yy,corners[0].z))).normalized()
                hit,p,_,_,obj,_=scene.ray_cast(deps,origin,direction)
                label=int(obj.get("semantic_id",0)) if hit else 0
                counts[label]=counts.get(label,0)+1
                if hit and (p-origin).length<.22:near+=1
        utility=sum(counts.get(k,0) for k in range(12,18))/(n*n)
        ground=sum(counts.get(k,0) for k in range(4,12))/(n*n)
        fixed=sum(counts.get(k,0) for k in (1,2,3,18))/(n*n)
        mobile=sum(counts.get(k,0) for k in (19,20,21))/(n*n)
        sky=counts.get(0,0)/(n*n)
        score= -4*near/(n*n) -.65*max(0,mobile-.28)
        if view=="inspection" and not closed:
            score+=3.0*min(utility,.38)+.35*min(ground,.45)-.40*sky
        else:
            score+=.7*min(fixed,.40)+.6*min(ground,.45)+.8*min(utility,.20)-.4*max(0,sky-.35)
        return score,utility,near
    candidates=[]
    for attempt in range(6):
        reverse=cr.choice((-1,1))
        side=cr.choice((-1,1))
        if view=="inspection" and not closed:
            y=cr.uniform(-3.,4.)
            # Never put the camera inside the main trench wall or below grade.
            location=(side*(width/2+cr.uniform(.30,.75)),y,cr.uniform(1.05,1.75))
            target=Vector((cr.uniform(-width*.22,width*.22),y+reverse*cr.uniform(.15,1.0),-depth+.16))
            lens=cr.uniform(22,34)
        elif view=="oblique":
            location=(side*cr.uniform(2.1,3.8),reverse*cr.uniform(3.,7.),cr.uniform(1.25,2.0))
            target=Vector((0,cr.uniform(-2,3),-.22))
            lens=cr.uniform(20,29)
        else:
            location=(cr.uniform(-2.2,2.2),reverse*cr.uniform(6.,9.5),cr.uniform(1.25,2.05))
            target=Vector((cr.uniform(-.45,.45),-reverse*cr.uniform(1.,4.5),-.18))
            lens=cr.uniform(19,30)
        if curvature:
            location=route_point(*location)
            target=route_point(*target)
        cam.location=location
        cam.rotation_euler=(target-cam.location).to_track_quat("-Z","Y").to_euler()
        cam.data.lens=lens
        bpy.context.view_layer.update()
        score,utility,near=camera_score()
        # A small deterministic exploration preference preserves diverse views
        # rather than always selecting the most utility-heavy composition.
        score+=cr.uniform(0,.14)
        candidates.append((score,tuple(cam.location),tuple(cam.rotation_euler),lens,utility,near))
    safe=[candidate for candidate in candidates if candidate[-1]==0]
    chosen=max(safe or candidates,key=lambda item:item[0])
    _,location,rotation,lens,utility,near=chosen
    cam.location=location;cam.rotation_euler=rotation;cam.data.lens=lens
    bpy.context.view_layer.update()
    scene["view_metadata"]=json.dumps({"candidate_count":len(candidates),
        "camera_location_m":list(location),"lens_mm":lens,
        "sampled_utility_fraction":utility,"near_ray_count":near,
        "fallback_no_clear_candidate":not bool(safe)})
    scene["route_geometry"]=json.dumps({"kind":route_kind,"curvature_per_m":curvature,
        "curve_start_y_m":curve_start,"coordinate_system":"local centreline arc length",
        "centreline_m":[list(route_point(0,y,0,False)) for y in range(-12,13)]})
    scene["context_detail"]=json.dumps(context_detail)
    scene["traffic_detail"]=json.dumps(traffic_detail)
    scene["worker_detail"]=json.dumps(worker_detail)
    scene["utility_detail"]=json.dumps(utility_detail)
    scene["architecture_detail"]=json.dumps(architecture_detail)
    scene["earth_detail"]=json.dumps(earth_detail)
    scene["machine_detail"]=json.dumps(machine_detail)
    scene["surface_detail"]=json.dumps(surface_detail)
    scene["vegetation_season"]=season
    scene["street_layout"]=street_layout
    scene["trench_stage"]="closed" if closed else ("partial" if partial else "open")
    if "target_form_metadata" in scene:
        del scene["target_form_metadata"]
    if target_form is not None:
        actual=any(ob.get("fitting_kind") in FITTING_FAMILY_BY_KIND
                   and FITTING_FAMILY_BY_KIND[ob["fitting_kind"]]==target_form
                   for ob in scene.objects)
        assert not target_placed or actual
        scene["target_form_metadata"]=json.dumps({"requested":target_form,
            "forced_placement":target_placed,"geometry_present":actual,
            "scope":"experimental; visibility and model accuracy unverified"})
    scene["trench_metadata"]=json.dumps({"width_m":round(width,4),"depth_m":round(depth,4),
                                        "utilities":utilities,"fill_top_m":fill_top,
                                        "junction":junction,"crossings":crossings})
    return scene

def geometry_fingerprint(scene,labels):
    # Hash actual world-space vertices of tagged objects, independent of names.
    objects=[]
    for obj in scene.objects:
        label=obj.get("semantic_id")
        if obj.type!="MESH" or label not in labels:continue
        verts=sorted(tuple(round(float(c),5) for c in obj.matrix_world@v.co) for v in obj.data.vertices)
        objects.append((label,verts))
    payload=json.dumps(sorted(objects),separators=(",",":")).encode()
    return hashlib.sha256(payload).hexdigest()

def reference_inventory(scene,site_id):
    """Synthetic ground truth for fixed mesh components, not inferred objects.
    Geometry identities are scoped to one site and exclude exact duplicates.
    A semantic class is only a potential reference, not proof of stability.
    """
    by_hash={}
    for obj in scene.objects:
        label=obj.get("semantic_id")
        if obj.type!="MESH" or label not in (1,2,3,18):continue
        verts=sorted(tuple(round(float(c),5) for c in obj.matrix_world@v.co) for v in obj.data.vertices)
        if not verts:continue
        key=hashlib.sha256(json.dumps([site_id,label,verts],separators=(",",":")).encode()).hexdigest()
        by_hash.setdefault(key,[]).append((obj.name,int(label),verts,obj.get("reference_group")))
    lookup={};inventory={}
    for index,key in enumerate(sorted(by_hash),1):
        # 0 = non-reference; 255 = unknown (shared camera mask convention).
        iid=index if index<255 else index+1
        entries=by_hash[key]
        if len(entries)!=1:continue
        name,label,verts,group=entries[0]
        bounds=[[min(v[i] for v in verts) for i in range(3)],
                [max(v[i] for v in verts) for i in range(3)]]
        lookup[name]=iid
        inventory[iid]={"geometry_id":key,"semantic_id":label,"bounds_m":bounds,
                        "assembly_key":group}
    # Only explicitly authored assemblies are grouped. Avoid distance-based
    # merging of adjacent buildings or identical neighbouring covers.
    assemblies={}
    for entry in inventory.values():
        group=entry["assembly_key"]
        if group is not None:assemblies.setdefault(group,[]).append(entry["geometry_id"])
    for entry in inventory.values():
        group=entry["assembly_key"]
        entry["object_id"]=hashlib.sha256(json.dumps([site_id,group,sorted(assemblies[group])],separators=(",",":")).encode()).hexdigest() if group is not None else entry["geometry_id"]
    return lookup,inventory

def mask_rows(scene,family_ids=None,instance_ids=None,instance_lookup=None,
              reference_ids=None,reference_lookup=None):
    cam=scene.camera
    corners=cam.data.view_frame(scene=scene)
    lo_x=min(v.x for v in corners);hi_x=max(v.x for v in corners)
    lo_y=min(v.y for v in corners);hi_y=max(v.y for v in corners)
    z=corners[0].z
    transform=cam.matrix_world;origin=transform.translation.copy()
    rotation=transform.to_3x3();deps=bpy.context.evaluated_depsgraph_get()
    rows=[]
    for y in range(SIZE):
        cy=hi_y-(y+.5)*(hi_y-lo_y)/SIZE
        row=[]
        for x in range(SIZE):
            cx=lo_x+(x+.5)*(hi_x-lo_x)/SIZE
            direction=(rotation@Vector((cx,cy,z))).normalized()
            hit,_,_,_,obj,_=scene.ray_cast(deps,origin,direction)
            label=int(obj.get("semantic_id",0)) if hit else 0
            if not 0<=label<NUM_CLASSES:raise RuntimeError("Invalid semantic ID")
            if family_ids is not None and hit:
                family_ids[y,x]=obj.get("fitting_family_id",255)
            if instance_ids is not None and hit:
                instance_ids[y,x]=instance_lookup.get(obj.get("fitting_instance_id"),255)
            if reference_ids is not None and hit:
                reference_ids[y,x]=reference_lookup.get(obj.name,255 if label in (1,2,3,18) else 0)
            row.append(label)
        rows.append(row)
    return rows

def generate(root,counts,shard_index=0,shard_count=1,start_counts=(0,0,0),focus_training=False):
    if not 0 <= shard_index < shard_count <= max(counts):
        raise ValueError("Invalid render shard")
    if len(start_counts)!=len(counts) or any(not 0<=start<=count for start,count in zip(start_counts,counts)):
        raise ValueError("Invalid existing split counts")
    uc.self_test()
    camera_self_test()
    capture_schedule_self_test()
    root=Path(root);root.mkdir(parents=True,exist_ok=False)
    (root/"images").mkdir();(root/"masks").mkdir()
    (root/"fitting_masks").mkdir()
    (root/"fitting_instances").mkdir()
    samples=[]
    for split_index,(split,count,base,start) in enumerate(zip(
            ("train","val","test"),counts,(110000,150000,190000),start_counts)):
        first=start+(shard_index-start)%shard_count
        for i in range(first,count,shard_count):
            site_index=i//2;visit=i%2
            seed=base+site_index
            closed=site_index%3==2
            partial=site_index%3==1
            view=("overview","inspection","oblique")[i%3]
            if closed and view=="inspection":view="overview"
            focus_form=None
            if focus_training and split=="train" and site_index%5==2:
                focus_form=("T_Stueck","Reduktion")[(site_index//5)%2]
                closed=partial=False
                view="inspection"
            weather,mode=capture_conditions(i,split_index)
            lighting_profile=capture_lighting_profile(i,split_index,weather)
            scene=build(seed,closed=closed,view=view,weather=weather,visit=visit,partial=partial,
                        lighting_profile=lighting_profile,target_form=focus_form)
            applied=json.loads(scene["lighting_metadata"])
            assert applied["lighting_profile"]==lighting_profile
            factor=(1.15 if weather=="clear" else 1.35) if lighting_profile=="diffuse_v52" else 1.
            assert math.isclose(applied["sky_strength"],applied["original_sky_strength"]*factor)
            if lighting_profile=="diffuse_v52":assert applied["tonal_look"]=="AgX - Medium Low Contrast"
            stable_hash=geometry_fingerprint(scene,{1,2,3,18})
            movable_hash=geometry_fingerprint(scene,{19,20,21})
            img=f"images/{split}_{seed}_{visit}.png";mask=f"masks/{split}_{seed}_{visit}.png"
            scene.render.filepath=str((root/img).resolve())
            bpy.ops.render.render(write_still=True)
            family_ids=np.full((SIZE,SIZE),255,dtype=np.uint8)
            # Frame-local instance IDs separate multiple fittings of the same
            # family. All parts of one assembly share a single ID.
            by_instance={}
            for ob in scene.objects:
                key=ob.get("fitting_instance_id")
                if key is None:continue
                entry=by_instance.setdefault(key,{"family_id":int(ob["fitting_family_id"]),"kind":None})
                assert entry["family_id"]==int(ob["fitting_family_id"])
                if ob.get("fitting_kind"):entry["kind"]=ob["fitting_kind"]
            assert len(by_instance)<255
            lookup={key:k for k,key in enumerate(sorted(by_instance),1)}
            instances={lookup[key]:value for key,value in by_instance.items()}
            assert all(v["kind"] is not None for v in instances.values())
            instance_ids=np.full((SIZE,SIZE),255,dtype=np.uint8)
            rows=mask_rows(scene,family_ids,instance_ids,lookup)
            capture_seed=seed+visit*100043
            exposure_mode=EXPOSURE_MODES[(i//4+i%4+2*split_index)%4]
            # Keep clean captures common; contamination varies independently
            # of class, weather, optical warp and the exposure schedule.
            lens_rng=random.Random(f"lens:{capture_seed}:{split_index}")
            lens_mode=lens_rng.choice(("clean","clean","clean","dust","mud","water_smear"))
            rows=apply_camera(root/img,rows,mode,capture_seed,exposure_mode,lens_mode)
            if mode in ("handheld","wide_angle"):
                # Replay the identical geometric transform and boundary exclusions.
                _,family_ids=camera_effect(np.zeros((SIZE,SIZE,3),dtype=np.uint8),family_ids,mode,capture_seed)
                _,instance_ids=camera_effect(np.zeros((SIZE,SIZE,3),dtype=np.uint8),instance_ids,mode,capture_seed)
            family_ids[np.asarray(rows)==255]=255
            instance_ids[(np.asarray(rows)==255)|(family_ids==255)]=255
            for iid,entry in instances.items():
                pixels=instance_ids==iid
                assert np.all(family_ids[pixels]==entry["family_id"])
                entry["visible_pixels"]=int(pixels.sum())
            assert set(np.unique(instance_ids))<=set(instances)|{255}
            instance_path="fitting_instances/"+Path(mask).name
            grayscale_png(root/instance_path,instance_ids)
            family_path="fitting_masks/"+Path(mask).name
            grayscale_png(root/family_path,family_ids)
            grayscale_png(root/mask,rows)
            classes=sorted({v for row in rows for v in row if v!=255})
            if len(classes)<3:raise RuntimeError("Insufficient visible geometry")
            samples.append({"image":img,"mask":mask,"fitting_family_mask":family_path,"fitting_instance_mask":instance_path,"fitting_instances":instances,"split":split,
                "site_group":f"procedural_3d_{seed}","seed":seed,"source_type":"synthetic_3d_v44","context_detail":json.loads(scene["context_detail"]),"traffic_detail":json.loads(scene["traffic_detail"]),"worker_detail":json.loads(scene["worker_detail"]),"utility_detail":json.loads(scene["utility_detail"]),"architecture_detail":json.loads(scene["architecture_detail"]),"earth_detail":json.loads(scene["earth_detail"]),"machine_detail":json.loads(scene["machine_detail"]),"view_metadata":json.loads(scene["view_metadata"]),"surface_detail":json.loads(scene["surface_detail"]),"route_geometry":json.loads(scene["route_geometry"]),"lighting":json.loads(scene["lighting_metadata"]),"vegetation_season":scene["vegetation_season"],"camera_effect":mode,"street_layout":scene["street_layout"],
                "trench_stage":scene["trench_stage"],"trench_metadata":json.loads(scene["trench_metadata"]),
                "visit":visit,"stable_geometry_sha256":stable_hash,"movable_geometry_sha256":movable_hash,
                "visible_classes":classes,"camera_view":view,"closed_trench":closed,"weather":weather,"exposure_mode":exposure_mode,"lens_mode":lens_mode,
                "commercial_training_authorized":True,
                "rights_record":"original procedural geometry and materials; no external assets"})
            if focus_form is not None:
                samples[-1]["form_target"]=json.loads(scene["target_form_metadata"])
            print("RENDERED",split,seed,classes,flush=True)
    (root/"manifest.json").write_text(json.dumps({"schema_version":1,"fitting_family_ids":FITTING_FAMILIES,"fitting_family_ignore":255,"fitting_instance_ignore":255,"samples":samples},indent=2))

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("output");p.add_argument("--train",type=int,default=3)
    p.add_argument("--val",type=int,default=1);p.add_argument("--test",type=int,default=1)
    p.add_argument("--shard-index",type=int,default=0)
    p.add_argument("--shard-count",type=int,default=1)
    p.add_argument("--start-counts",nargs=3,type=int,default=(0,0,0),metavar=("TRAIN","VAL","TEST"))
    p.add_argument("--focus-training",action="store_true")
    a=p.parse_args(sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else [])
    if min(a.train,a.val,a.test)<1 or max(a.train,a.val,a.test)>10000:p.error("counts must be 1..10000")
    generate(a.output,(a.train,a.val,a.test),a.shard_index,a.shard_count,a.start_counts,a.focus_training)
