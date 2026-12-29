% SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
% SPDX-License-Identifier: GPL-3.0-or-later

prologues := 3;
if outputformat = "png":
  hppp := .5;
  vppp := .5;
  outputformatoptions := "format=rgba antialias=best";
else:
  outputformat := "svg";
fi;
fontmapfile "+lm-ec.map";

% Logical Swing coordinates. The artwork and key bounds use the same grid.
boardWidth := 898;
boardHeight := 280;
margin := 5; % around the case; it is not exported
keyLeft := 30;
keyTop := 68;
halfKeyPitch := 20;
rowPitch := 36;
keyGap := 2;

vardef rgb(expr r, g, b) = (r/255, g/255, b/255) enddef;
vardef at(expr x, y) = (x, boardHeight-y) enddef;

vardef rectangular(expr x, y, w, h) =
  unitsquare xscaled w yscaled h shifted at(x,y+h)
enddef;

vardef rounded(expr x, y, w, h, r) =
  save q; path q;
  q := quartercircle scaled (2r);
  (q shifted at(x+w-r,y+r))
  -- (q rotated 90 shifted at(x+r,y+r))
  -- (q rotated 180 shifted at(x+r,y+h-r))
  -- (q rotated 270 shifted at(x+w-r,y+h-r))
  -- cycle
enddef;

vardef shade(expr area, upper, lower, steps) =
  save strips, leftEdge, bottomEdge, w, h, dy;
  picture strips;
  leftEdge := xpart llcorner area;
  bottomEdge := ypart llcorner area;
  w := xpart urcorner area - leftEdge;
  h := ypart urcorner area - bottomEdge;
  dy := h/steps;
  strips := image(
    for band = 0 upto steps - 1:
      fill unitsquare xscaled w yscaled (dy + 1)
        shifted (leftEdge, bottomEdge + band*dy)
        withcolor (band/(steps-1))[lower,upper];
    endfor;
  );
  clip strips to area;
  draw strips;
enddef;

color plastic, plasticShade, plasticEdge, wellEdge, wellInk, badgeInk, keyInk;
plastic := rgb(228,221,206);
plasticShade := rgb(200,190,172);
plasticEdge := rgb(152,139,118);
wellEdge := rgb(175,163,143);
wellInk := rgb(41,38,33);
badgeInk := rgb(64,70,78);
keyInk := rgb(44,41,36);

def well(expr x, w) =
  fill rounded(x,63,w,188,3.5) withcolor wellEdge;
  fill rounded(x+2,65,w-4,184,2.5) withcolor wellInk;
enddef;

def ibmBar(expr row)(text segments) =
  for edges = segments:
    fill rectangular(34+.12*xpart edges,17+2.04row,.12*(ypart edges-xpart edges),1.08)
      withcolor badgeInk;
  endfor;
enddef;

def casework =
  fill rounded(5,5,888,270,7) withcolor plasticEdge;
  shade(rounded(6,6,886,268,6.5), plastic, plasticShade, 48);
  shade(rounded(6,261,886,13,6), plasticShade, plasticEdge, 16);
  fill rounded(23,54,852,3,1.5) withcolor plastic;
  well(25,88);
  well(126,747);
  fill rounded(30,14,46,37,1.5) withcolor rgb(185,187,188);

  % The positive eight-bar IBM mark on the Personal Computer badge.
  ibmBar(0)((0,62),(71,160),(178,229),(269,320));
  ibmBar(1)((0,62),(71,170),(178,237),(262,320));
  ibmBar(2)((18,44),(89,116),(142,171),(196,242),(257,302));
  ibmBar(3)((18,44),(89,166),(196,302));
  ibmBar(4)((18,44),(89,167),(196,222),(228,269),(276,302));
  ibmBar(5)((18,44),(89,116),(142,171),(196,222),(234,264),(276,302));
  ibmBar(6)((0,62),(71,170),(178,222),(240,258),(276,320));
  ibmBar(7)((0,62),(71,160),(178,222),(246,252),(276,320));
  draw ("Personal" infont "ec-lmsso10") scaled .7 shifted at(34,40) withcolor badgeInk;
  draw ("Computer" infont "ec-lmsso10") scaled .7 shifted at(34,48) withcolor badgeInk;
enddef;

def legend(expr label, x, y, primary) =
  begingroup
    save ahlength, glyph, fontName, fontScale;
    numeric ahlength, fontScale; picture glyph; string fontName;
    ahlength := 3;
    drawoptions(withpen pencircle scaled .8 withcolor keyInk);
    if label = "<left>": drawarrow at(x+8,y-3)--at(x,y-3);
    elseif label = "<right>": drawarrow at(x,y-3)--at(x+8,y-3);
    elseif label = "<up>": drawarrow at(x+3,y+1)--at(x+3,y-7);
    elseif label = "<down>": drawarrow at(x+3,y-7)--at(x+3,y+1);
    elseif label = "<enter>": drawarrow at(x+8,y-8)--at(x+8,y-3)--at(x,y-3);
    elseif label = "<shift>":
      draw at(x+2,y)--at(x+2,y-4)--at(x,y-4)--at(x+4,y-8)
        --at(x+8,y-4)--at(x+6,y-4)--at(x+6,y)--cycle;
    elseif label <> "":
      if primary: fontName := "ec-lmssbx10"; fontScale := 1;
      else: fontName := "ec-lmss10"; fontScale := .9;
      fi;
      glyph := (label infont fontName) scaled fontScale;
      draw glyph shifted at(x,y) withcolor keyInk;
    fi;
    drawoptions();
  endgroup;
enddef;

vardef keycap(expr x, y, w, h, dark, state, first, second) =
  save cap, faceTop;
  color cap; numeric faceTop;
  if dark: cap := rgb(189,182,168); else: cap := rgb(228,223,209); fi;
  faceTop := y+1;
  if state = 1: cap := .38[cap,white]; fi;
  if state = 2: cap := rgb(197,165,116); faceTop := y+4; fi;
  shade(rounded(x,y,w,h,2.5), rgb(148,138,121), rgb(94,87,76), 10);
  fill rounded(x+3,faceTop,w-6,y+h-6-faceTop,2.5) withcolor cap;
  legend(first,x+6,faceTop+11,true);
  legend(second,x+6,faceTop+21,false);
enddef;

picture normal, hovered, pressed;
normal := image(casework);
hovered := nullpicture;
pressed := nullpicture;
string tab, keyFile;
tab := char 9;
keyFile := "keyboard-keys.tsv";

vardef key(expr scan, col, row, cols, rows, dark, latch, first, second, name) =
  save x, y, w, h;
  x := keyLeft + col*halfKeyPitch;
  y := keyTop + row*rowPitch;
  w := cols*halfKeyPitch-keyGap;
  h := rows*rowPitch-keyGap;
  addto normal also image(keycap(x,y,w,h,dark,0,first,second));
  addto hovered also image(keycap(x,y,w,h,dark,1,first,second));
  addto pressed also image(keycap(x,y,w,h,dark,2,first,second));
  write decimal scan & tab & if latch: "1" else: "0" fi & tab
    & decimal(x-margin) & tab & decimal(y-margin) & tab & decimal w & tab & decimal h & tab & name to keyFile;
enddef;

vardef standardKey(expr scan, col, row, first, second) =
  key(scan,col,row,2,1,false,false,first,second,
    if second = "": first else: first & " " & second fi);
enddef;

def letterRow(expr scan, col, row)(text labels) =
  begingroup
    save i; i := 0;
    for label = labels:
      standardKey(scan+i,col+2i,row,label,"");
      i := i+1;
    endfor;
  endgroup;
enddef;

% IBM 5160 US 83-key layout, scan codes in decimal.
for row = 0 upto 4:
  for col = 0 upto 1:
    key(59+2row+col,2col,row,2,1,true,false,
      "F" & decimal(1+2row+col),"","F" & decimal(1+2row+col));
  endfor;
endfor;

key(1,5,0,2,1,true,false,"Esc","","Escape");
standardKey(2,7,0,"!","1");
standardKey(3,9,0,"@","2");
standardKey(4,11,0,"#","3");
standardKey(5,13,0,"$","4");
standardKey(6,15,0,"%","5");
standardKey(7,17,0,"^","6");
standardKey(8,19,0,"&","7");
standardKey(9,21,0,"*","8");
standardKey(10,23,0,"(","9");
standardKey(11,25,0,")","0");
standardKey(12,27,0,"_","-");
standardKey(13,29,0,"+","=");
key(14,31,0,3,1,true,false,"<left>","","Backspace");

key(15,5,1,3,1,true,false,"Tab","","Tab");
letterRow(16,8,1)("Q","W","E","R","T","Y","U","I","O","P");
standardKey(26,28,1,"{","[");
standardKey(27,30,1,"}","]");
key(28,32,1,2,2,true,false,"<enter>","","Enter");

key(29,5,2,3,1,true,true,"Ctrl","","Ctrl");
letterRow(30,8,2)("A","S","D","F","G","H","J","K","L");
standardKey(39,26,2,":",";");
standardKey(40,28,2,char 34,"'");
standardKey(41,30,2,"~","`");

key(42,5,3,2,1,true,true,"<shift>","","Left Shift");
standardKey(43,7,3,"|",char 92);
letterRow(44,9,3)("Z","X","C","V","B","N","M");
standardKey(51,23,3,"<",",");
standardKey(52,25,3,">",".");
standardKey(53,27,3,"?","/");
key(54,29,3,3,1,true,true,"<shift>","","Right Shift");
standardKey(55,32,3,"*","PrtSc");

key(56,5,4,4,1,true,true,"Alt","","Alt");
key(57,9,4,21,1,false,false,"","","Space");
key(58,30,4,4,1,true,false,"Caps","Lock","Caps Lock");

key(69,34,0,4,1,true,false,"Num","Lock","Num Lock");
key(70,38,0,4,1,true,false,"Scroll","Lock","Scroll Lock");
standardKey(71,34,1,"7","Home");
key(72,36,1,2,1,false,false,"8","<up>","8 Up");
standardKey(73,38,1,"9","PgUp");
standardKey(74,40,1,"-","");
key(75,34,2,2,1,false,false,"4","<left>","4 Left");
standardKey(76,36,2,"5","");
key(77,38,2,2,1,false,false,"6","<right>","6 Right");
key(78,40,2,2,3,true,false,"+","","Keypad Plus");
standardKey(79,34,3,"1","End");
key(80,36,3,2,1,false,false,"2","<down>","2 Down");
standardKey(81,38,3,"3","PgDn");
key(82,34,4,3,1,false,false,"0","Ins","0 Ins");
key(83,37,4,3,1,false,false,".","Del","Keypad Delete");

write EOF to keyFile;

def keyboardFigure(expr number, artwork, filename) =
  outputtemplate := filename & "." & outputformat;
  beginfig(number);
    draw artwork;
    setbounds currentpicture to rectangular(margin,margin,
      boardWidth-2margin,boardHeight-2margin);
  endfig;
enddef;

keyboardFigure(1,normal,"keyboard");
keyboardFigure(2,hovered,"keyboard-hover");
keyboardFigure(3,pressed,"keyboard-pressed");
end
