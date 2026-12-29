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

% Logical Swing coordinates. PNG pictures have twice as many pixels, and so do the bounds of keys.
boardWidth := 898;
boardHeight := 326;
keyLeft := 28;
keyTop := 68;
keyPitch := 74;
rowPitch := 66;
keyWidth := 56;
keyHeight := 38;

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

color caseUpper, caseLower, caseEdge, rubber, rubberHover, rubberPressed;
color whiteInk, greenInk, redInk, symbolInk;
caseUpper := rgb(46,46,49);
caseLower := rgb(26,26,28);
caseEdge := rgb(12,12,13);
rubber := rgb(82,93,107);
rubberHover := rgb(104,117,133);
rubberPressed := rgb(32,104,158);
whiteInk := rgb(245,245,242);
greenInk := rgb(74,200,96);
redInk := rgb(255,92,80);
symbolInk := rgb(255,158,146);

string labelFont, letterFont;
labelFont := "ec-lmssdc10";
letterFont := "ec-lmssbx10";

% Text by its baseline. Anchor 0 is its left edge, .5 its center, 1 its right edge.
% The fonts have a visible glyph for a space, so words are put next to each other.
vardef textAt(expr content, fontName, size, x, y, anchor, ink) =
  save glyphs, word, c; picture glyphs; string word, c;
  glyphs := nullpicture;
  word := "";
  for i = 1 upto length content:
    c := substring (i-1,i) of content;
    if c = " ":
      addto glyphs also (word infont fontName) shifted (xpart urcorner glyphs,0);
      setbounds glyphs to unitsquare xscaled (xpart urcorner glyphs + 3) yscaled 1;
      word := "";
    else: word := word & c;
    fi;
  endfor;
  addto glyphs also (word infont fontName) shifted (xpart urcorner glyphs,0);
  glyphs := glyphs scaled size;
  draw glyphs shifted (at(x,y) - (anchor*(xpart urcorner glyphs),0)) withcolor ink;
enddef;

% Arrow with its center in the point
vardef arrowAt(expr x, y, angle, ink) =
  save ahlength; ahlength := 4;
  drawarrow ((-4,0)--(4,0)) rotated angle shifted at(x,y)
    withpen pencircle scaled 1.2 withcolor ink;
enddef;

vardef label(expr content, x, y, ink) =
  if content = "<left>": arrowAt(x,y-3.2,180,ink);
  elseif content = "<right>": arrowAt(x,y-3.2,0,ink);
  elseif content = "<up>": arrowAt(x,y-3.2,90,ink);
  elseif content = "<down>": arrowAt(x,y-3.2,-90,ink);
  elseif content = "<copyright>":
    draw fullcircle scaled 9 shifted at(x,y-3.2) withpen pencircle scaled .8 withcolor ink;
    textAt("c", labelFont, .8, x, y-1.4, .5, ink);
  elseif length content = 1: textAt(content, letterFont, 1.05, x, y, .5, ink); % brackets are too thin in the other font
  elseif content <> "": textAt(content, labelFont, .95, x, y, .5, ink);
  fi;
enddef;

def rainbow =
  begingroup
    save stripes, i; picture stripes; numeric i;
    stripes := image(
      i := 0;
      for ink = rgb(216,38,44), rgb(246,212,40), rgb(46,170,74), rgb(38,160,214):
        fill (at(836+13i,boardHeight)--at(849.4+13i,boardHeight)
          --at(969.4+13i,0)--at(956+13i,0)--cycle) withcolor ink;
        i := i+1;
      endfor;
    );
    clip stripes to rounded(6,6,886,314,9.5);
    draw stripes;
  endgroup;
enddef;

def casework =
  fill rounded(5,5,888,316,10) withcolor caseEdge;
  shade(rounded(6,6,886,314,9.5), caseUpper, caseLower, 40);
  rainbow;
  textAt("sinclair", letterFont, 2, keyLeft, 33, 0, whiteInk);
  textAt("ZX Spectrum", "ec-lmss10", 1.7, keyLeft+9.75*keyPitch+keyWidth, 33, 1, whiteInk);
enddef;

% Block graphics: 1 = upper right, 2 = upper left, 4 = lower right, 8 = lower left quarter
vardef blockGraphics(expr code, x, y) =
  save half; half := 5;
  if odd code: fill rectangular(x+half,y,half,half) withcolor whiteInk; fi;
  if odd (code div 2): fill rectangular(x,y,half,half) withcolor whiteInk; fi;
  if odd (code div 4): fill rectangular(x+half,y+half,half,half) withcolor whiteInk; fi;
  draw rectangular(x,y,2half,2half) withpen pencircle scaled .8 withcolor whiteInk;
enddef;

% The cap of a pressed key is lower. All states stay in the bounds of the key.
vardef keycap(expr x, y, w, state)(text legends) =
  save cap, faceTop, faceHeight;
  color cap; numeric faceTop, faceHeight;
  cap := if state = 1: rubberHover elseif state = 2: rubberPressed else: rubber fi;
  faceTop := y if state = 2: +2 fi;
  faceHeight := keyHeight-3;
  fill rounded(x,y,w,keyHeight,5) withcolor rgb(8,8,9);
  shade(rounded(x,faceTop,w,faceHeight,5), .16[cap,white], .28[cap,black], 24);
  shade(rounded(x+1.5,faceTop+1.5,w-3,faceHeight-4,4), .06[cap,white], cap, 16);
  legends;
enddef;

picture normal, hovered, pressed;
normal := image(casework);
hovered := nullpicture;
pressed := nullpicture;
string tab, keyFile;
tab := char 9;
keyFile := "keyboard-keys.tsv";

def key(expr number, col, row, cols, latch, name)(text legends) =
  begingroup
    save x, y, w;
    x := keyLeft + col*keyPitch;
    y := keyTop + row*rowPitch;
    w := (cols-1)*keyPitch + keyWidth;
    addto normal also image(keycap(x,y,w,0)(legends));
    addto hovered also image(keycap(x,y,w,1)(legends));
    addto pressed also image(keycap(x,y,w,2)(legends));
    write decimal number & tab & if latch: "1" else: "0" fi & tab
      & decimal 2x & tab & decimal 2y & tab & decimal 2w & tab & decimal 2keyHeight & tab & name to keyFile;
  endgroup;
enddef;

def onCase(expr col, row, dy, content, ink) =
  addto normal also image(label(content, keyLeft+col*keyPitch+keyWidth/2, keyTop+row*rowPitch+dy, ink));
enddef;

def digitKey(expr number, col, digit, symbol, block, control, extended) =
  key(number, col, 0, 1, false, digit)(
    textAt(digit, letterFont, 1.35, x+7, faceTop+15, 0, whiteInk);
    textAt(symbol, letterFont, 1.1, x+8, faceTop+29, 0, symbolInk);
    if block >= 0: blockGraphics(block, x+w-19, faceTop+6); fi;
  );
  onCase(col, 0, -4, control, whiteInk);
  onCase(col, 0, keyHeight+9, extended, redInk);
enddef;

def colourName(expr col, name, ink) =
  onCase(col, 0, -14.5, name, ink);
enddef;

def letterKey(expr number, col, row, letter, symbol, keyword, upper, lower) =
  key(number, col, row, 1, false, letter)(
    textAt(letter, letterFont, 1.35, x+7, faceTop+15, 0, whiteInk);
    if (symbol = "<up>") or (symbol = "<copyright>"): label(symbol, x+w-13, faceTop+13.5, symbolInk);
    elseif (symbol = ".") or (symbol = ",") or (symbol = ":") or (symbol = ";"):
      textAt(symbol, letterFont, 1.5, x+w-8, faceTop+14, 1, symbolInk);
    elseif length symbol > 2: textAt(symbol, labelFont, 1, x+w-6, faceTop+14, 1, symbolInk);
    else: textAt(symbol, letterFont, 1.1, x+w-7, faceTop+14, 1, symbolInk);
    fi;
    textAt(keyword, labelFont, 1, x+w/2, faceTop+28, .5, whiteInk);
  );
  onCase(col, row, -4, upper, greenInk);
  onCase(col, row, keyHeight+9, lower, redInk);
enddef;

def wordKey(expr number, col, row, cols, latch, first, second, ink, name) =
  key(number, col, row, cols, latch, name)(
    if second = "": textAt(first, labelFont, 1.1, x+w/2, faceTop+21, .5, ink);
    else:
      textAt(first, labelFont, 1.1, x+w/2, faceTop+15, .5, ink);
      textAt(second, labelFont, 1.1, x+w/2, faceTop+27, .5, ink);
    fi;
  );
enddef;

% Keys have numbers from the matrix: half-row * 5 + bit, where half-row n is selected by address line A(8+n).
digitKey(15,0,"1","!",1,"EDIT","DEF FN");
digitKey(16,1,"2","@",2,"CAPS LOCK","FN");
digitKey(17,2,"3","#",3,"TRUE VIDEO","LINE");
digitKey(18,3,"4","$",4,"INV. VIDEO","OPEN #");
digitKey(19,4,"5","%",5,"<left>","CLOSE #");
digitKey(24,5,"6","&",6,"<down>","MOVE");
digitKey(23,6,"7","'",7,"<up>","ERASE");
digitKey(22,7,"8","(",0,"<right>","POINT");
digitKey(21,8,"9",")",-1,"GRAPHICS","CAT");
digitKey(20,9,"0","_",-1,"DELETE","FORMAT");

colourName(0,"BLUE",rgb(112,140,255));
colourName(1,"RED",rgb(255,80,72));
colourName(2,"MAGENTA",rgb(240,104,236));
colourName(3,"GREEN",rgb(74,216,96));
colourName(4,"CYAN",rgb(80,220,230));
colourName(5,"YELLOW",rgb(246,226,72));
colourName(6,"WHITE",white);
addto normal also image(
  fill rounded(keyLeft+9*keyPitch+keyWidth/2-17,keyTop-23,34,10,2) withcolor whiteInk;
);
colourName(9,"BLACK",black);

letterKey(10,.5,1,"Q","<=","PLOT","SIN","ASN");
letterKey(11,1.5,1,"W","<>","DRAW","COS","ACS");
letterKey(12,2.5,1,"E",">=","REM","TAN","ATN");
letterKey(13,3.5,1,"R","<","RUN","INT","VERIFY");
letterKey(14,4.5,1,"T",">","RAND","RND","MERGE");
letterKey(29,5.5,1,"Y","AND","RETURN","STR $","[");
letterKey(28,6.5,1,"U","OR","IF","CHR $","]");
letterKey(27,7.5,1,"I","AT","INPUT","CODE","IN");
letterKey(26,8.5,1,"O",";","POKE","PEEK","OUT");
letterKey(25,9.5,1,"P",char 34,"PRINT","TAB","<copyright>");

letterKey(5,.75,2,"A","STOP","NEW","READ","~");
letterKey(6,1.75,2,"S","NOT","SAVE","RESTORE","|");
letterKey(7,2.75,2,"D","STEP","DIM","DATA",char 92);
letterKey(8,3.75,2,"F","TO","FOR","SGN","{");
letterKey(9,4.75,2,"G","THEN","GOTO","ABS","}");
letterKey(34,5.75,2,"H","<up>","GOSUB","SQR","CIRCLE");
letterKey(33,6.75,2,"J",char 21,"LOAD","VAL","VAL $");
letterKey(32,7.75,2,"K","+","LIST","LEN","SCREEN $");
letterKey(31,8.75,2,"L","=","LET","USR","ATTR");
wordKey(30,9.75,2,1,false,"ENTER","",whiteInk,"Enter");

wordKey(0,0,3,1.25,true,"CAPS","SHIFT",whiteInk,"Caps Shift");
letterKey(1,1.25,3,"Z",":","COPY","LN","BEEP");
letterKey(2,2.25,3,"X",char 191,"CLEAR","EXP","INK");
letterKey(3,3.25,3,"C","?","CONT","LPRINT","PAPER");
letterKey(4,4.25,3,"V","/","CLS","LLIST","FLASH");
letterKey(39,5.25,3,"B","*","BORDER","BIN","BRIGHT");
letterKey(38,6.25,3,"N",",","NEXT","INKEY $","OVER");
letterKey(37,7.25,3,"M",".","PAUSE","PI","INVERSE");
wordKey(36,8.25,3,1,true,"SYMBOL","SHIFT",symbolInk,"Symbol Shift");
wordKey(35,9.25,3,1.5,false,"BREAK","SPACE",whiteInk,"Space");

write EOF to keyFile;

def keyboardFigure(expr number, artwork, filename) =
  outputtemplate := filename & "." & outputformat;
  beginfig(number);
    draw artwork;
    setbounds currentpicture to rectangular(0,0,boardWidth,boardHeight);
  endfig;
enddef;

keyboardFigure(1,normal,"keyboard");
keyboardFigure(2,hovered,"keyboard-hover");
keyboardFigure(3,pressed,"keyboard-pressed");
end
