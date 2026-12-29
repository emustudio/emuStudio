/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
// Parser of both dialects. The lexer decides which instructions and registers exist.
parser grammar AsmParser;

options {
   tokenVocab = AsZ80Lexer;
}

rStart:
 (rLine EOL)* rLine? (PREP_END comment (EOL comment)*)? EOF
 ;

rSingleLine: rLine EOF;

rSingleEnd: label=ID_LABEL? PREP_END comment EOF;

rLine:
  label=ID_LABEL? statement=rStatement comment
  | label=ID_LABEL comment
  | comment
  ;

comment: COMMENT? | COMMENT2?;

rStatement:
  instr=rInstruction
  | pseudo=rPseudoCode
  | data=rData
  ;

rInstruction:
  i8080=rInstruction8080
  | z80=rInstructionZ80
  ;

rInstruction8080:
  rInstruction8080OneByte                                                                    # instr8bit
  | opcode=OPCODE_MVI reg=rRegister8080 SEP_COMMA expr=rExpression                        # instrRegExpr
  | opcode=OPCODE_LXI regpair=(REG_B|REG_D|REG_H|REG_SP) SEP_COMMA expr=rExpression   # instrRegPairExpr
  | opcode=OPCODE_LDA expr=rExpression                                                # instrExpr
  | opcode=OPCODE_STA expr=rExpression                                                # instrExpr
  | opcode=OPCODE_LHLD expr=rExpression                                               # instrExpr
  | opcode=OPCODE_SHLD expr=rExpression                                               # instrExpr
  | opcode=OPCODE_ADI expr=rExpression                                                # instrExpr
  | opcode=OPCODE_ACI expr=rExpression                                                # instrExpr
  | opcode=OPCODE_SUI expr=rExpression                                                # instrExpr
  | opcode=OPCODE_SBI expr=rExpression                                                # instrExpr
  | opcode=OPCODE_ANI expr=rExpression                                                # instrExpr
  | opcode=OPCODE_ORI expr=rExpression                                                # instrExpr
  | opcode=OPCODE_XRI expr=rExpression                                                # instrExpr
  | opcode=OPCODE_CPI expr=rExpression                                                # instrExpr
  | opcode=OPCODE_JMP expr=rExpression                                                # instrExpr
  | opcode=OPCODE_JC expr=rExpression                                                 # instrExpr
  | opcode=OPCODE_JNC expr=rExpression                                                # instrExpr
  | opcode=OPCODE_JZ expr=rExpression                                                 # instrExpr
  | opcode=OPCODE_JNZ expr=rExpression                                                # instrExpr
  | opcode=OPCODE_JM expr=rExpression                                                 # instrExpr
  | opcode=OPCODE_JP expr=rExpression                                                 # instrExpr
  | opcode=OPCODE_JPE expr=rExpression                                                # instrExpr
  | opcode=OPCODE_JPO expr=rExpression                                                # instrExpr
  | opcode=OPCODE_CALL expr=rExpression                                               # instrExpr
  | opcode=OPCODE_CC expr=rExpression                                                 # instrExpr
  | opcode=OPCODE_CNC expr=rExpression                                                # instrExpr
  | opcode=OPCODE_CZ expr=rExpression                                                 # instrExpr
  | opcode=OPCODE_CNZ expr=rExpression                                                # instrExpr
  | opcode=OPCODE_CM expr=rExpression                                                 # instrExpr
  | opcode=OPCODE_CP expr=rExpression                                                 # instrExpr
  | opcode=OPCODE_CPE expr=rExpression                                                # instrExpr
  | opcode=OPCODE_CPO expr=rExpression                                                # instrExpr
  | opcode=OPCODE_IN expr=rExpression                                                 # instrExpr
  | opcode=OPCODE_OUT expr=rExpression                                                # instrExpr
  ;

rInstruction8080OneByte:
  opcode=OPCODE_STC                                                                   # instrNoArgs
  | opcode=OPCODE_CMC                                                                 # instrNoArgs
  | opcode=OPCODE_CMA                                                                 # instrNoArgs
  | opcode=OPCODE_DAA                                                                 # instrNoArgs
  | opcode=OPCODE_NOP                                                                 # instrNoArgs
  | opcode=OPCODE_RLC                                                                 # instrNoArgs
  | opcode=OPCODE_RRC                                                                 # instrNoArgs
  | opcode=OPCODE_RAL                                                                 # instrNoArgs
  | opcode=OPCODE_RAR                                                                 # instrNoArgs
  | opcode=OPCODE_XCHG                                                                # instrNoArgs
  | opcode=OPCODE_XTHL                                                                # instrNoArgs
  | opcode=OPCODE_SPHL                                                                # instrNoArgs
  | opcode=OPCODE_PCHL                                                                # instrNoArgs
  | opcode=OPCODE_RET                                                                 # instrNoArgs
  | opcode=OPCODE_RC                                                                  # instrNoArgs
  | opcode=OPCODE_RNC                                                                 # instrNoArgs
  | opcode=OPCODE_RZ                                                                  # instrNoArgs
  | opcode=OPCODE_RNZ                                                                 # instrNoArgs
  | opcode=OPCODE_RM                                                                  # instrNoArgs
  | opcode=OPCODE_RP                                                                  # instrNoArgs
  | opcode=OPCODE_RPE                                                                 # instrNoArgs
  | opcode=OPCODE_RPO                                                                 # instrNoArgs
  | opcode=OPCODE_EI                                                                  # instrNoArgs
  | opcode=OPCODE_DI                                                                  # instrNoArgs
  | opcode=OPCODE_HLT                                                                 # instrNoArgs
  | opcode=OPCODE_INR reg=rRegister8080                                                   # instrReg
  | opcode=OPCODE_DCR reg=rRegister8080                                                   # instrReg
  | opcode=OPCODE_ADD reg=rRegister8080                                                   # instrReg
  | opcode=OPCODE_ADC reg=rRegister8080                                                   # instrReg
  | opcode=OPCODE_SUB reg=rRegister8080                                                   # instrReg
  | opcode=OPCODE_SBB reg=rRegister8080                                                   # instrReg
  | opcode=OPCODE_ANA reg=rRegister8080                                                   # instrReg
  | opcode=OPCODE_XRA reg=rRegister8080                                                   # instrReg
  | opcode=OPCODE_ORA reg=rRegister8080                                                   # instrReg
  | opcode=OPCODE_CMP reg=rRegister8080                                                   # instrReg
  | opcode=OPCODE_MOV dst=rRegister8080 SEP_COMMA src=rRegister8080                           # instrRegReg
  | opcode=OPCODE_STAX regpair=(REG_B|REG_D)                                          # instrRegPair
  | opcode=OPCODE_LDAX regpair=(REG_B|REG_D)                                          # instrRegPair
  | opcode=OPCODE_PUSH regpair=(REG_B|REG_D|REG_H|REG_PSW)                            # instrRegPair
  | opcode=OPCODE_POP regpair=(REG_B|REG_D|REG_H|REG_PSW)                             # instrRegPair
  | opcode=OPCODE_DAD regpair=(REG_B|REG_D|REG_H|REG_SP)                              # instrRegPair
  | opcode=OPCODE_INX regpair=(REG_B|REG_D|REG_H|REG_SP)                              # instrRegPair
  | opcode=OPCODE_DCX regpair=(REG_B|REG_D|REG_H|REG_SP)                              # instrRegPair
  | opcode=OPCODE_RST expr=rExpression                                                # instr8bitExpr
  ;

rRegister8080:
  REG_A
  | REG_B
  | REG_C
  | REG_D
  | REG_E
  | REG_H
  | REG_L
  | REG_M
  ;

rInstructionZ80:
  opcode=(OPCODE_Z80_RLC|OPCODE_Z80_RRC|OPCODE_Z80_RL|OPCODE_Z80_RR|OPCODE_Z80_SLA|OPCODE_Z80_SRA|OPCODE_Z80_SLL|OPCODE_Z80_SRL) d=rDisplacement SEP_COMMA r=rRegister2  # instrXDCB_R
  | opcode=(OPCODE_Z80_RLC|OPCODE_Z80_RRC|OPCODE_Z80_RL|OPCODE_Z80_RR|OPCODE_Z80_SLA|OPCODE_Z80_SRA|OPCODE_Z80_SLL|OPCODE_Z80_SRL) d=rDisplacement                       # instrXDCB
  | opcode=(OPCODE_Z80_BIT|OPCODE_Z80_RES|OPCODE_Z80_SET) n=rExpression SEP_COMMA d=rDisplacement SEP_COMMA r=rRegister2                               # instrXDCB_N_R
  | opcode=(OPCODE_Z80_BIT|OPCODE_Z80_RES|OPCODE_Z80_SET) n=rExpression SEP_COMMA d=rDisplacement                                                      # instrXDCB_N

  | opcode=OPCODE_Z80_IN r=rRegister2 SEP_COMMA SEP_LPAR REG_C SEP_RPAR             # instrED_R2
  | opcode=OPCODE_Z80_OUT SEP_LPAR REG_C SEP_RPAR SEP_COMMA r=rRegister2            # instrED_R2
  | opcode=OPCODE_Z80_IN SEP_LPAR REG_C SEP_RPAR                                    # instrED_C
  | opcode=OPCODE_Z80_OUT SEP_LPAR REG_C SEP_RPAR SEP_COMMA n=LIT_NUMBER            # instrED_C
  | opcode=OPCODE_Z80_SBC REG_HL SEP_COMMA rp=rRegPair                              # instrED_RP
  | opcode=OPCODE_Z80_ADC REG_HL SEP_COMMA rp=rRegPair                              # instrED_RP
  | opcode=OPCODE_Z80_LD SEP_LPAR nn=rExpression SEP_RPAR SEP_COMMA rp=(REG_BC|REG_DE|REG_SP)  # instrED_NN_RP
  | opcode=OPCODE_Z80_LD rp=(REG_BC|REG_DE|REG_SP) SEP_COMMA SEP_LPAR nn=rExpression SEP_RPAR  # instrED_RP_NN
  | opcode=OPCODE_Z80_IM im=(IM_0|IM_1|IM_2|IM_01)                                  # instrED_IM
  | opcode=OPCODE_Z80_LD dst=REG_I SEP_COMMA src=REG_A                              # instrED_RIA_RIA
  | opcode=OPCODE_Z80_LD dst=REG_A SEP_COMMA src=REG_I                              # instrED_RIA_RIA
  | opcode=OPCODE_Z80_LD dst=REG_R SEP_COMMA src=REG_A                              # instrED_RIA_RIA
  | opcode=OPCODE_Z80_LD dst=REG_A SEP_COMMA src=REG_R                              # instrED_RIA_RIA
  | opcode=(OPCODE_Z80_NEG|OPCODE_Z80_RETN|OPCODE_Z80_RETI|OPCODE_Z80_RLD|OPCODE_Z80_RRD|OPCODE_Z80_LDI|OPCODE_Z80_LDIR|OPCODE_Z80_CPI|OPCODE_Z80_CPIR|OPCODE_Z80_INI|OPCODE_Z80_INIR|OPCODE_Z80_OUTI|OPCODE_Z80_OTIR|OPCODE_Z80_LDD|OPCODE_Z80_LDDR|OPCODE_Z80_CPD|OPCODE_Z80_CPDR|OPCODE_Z80_IND|OPCODE_Z80_INDR|OPCODE_Z80_OUTD|OPCODE_Z80_OTDR)  # instrED

  | opcode=(OPCODE_Z80_RLC|OPCODE_Z80_RRC|OPCODE_Z80_RL|OPCODE_Z80_RR|OPCODE_Z80_SLA|OPCODE_Z80_SRA|OPCODE_Z80_SLL|OPCODE_Z80_SRL) r=rRegisterZ80  # instrCB
  | opcode=(OPCODE_Z80_BIT|OPCODE_Z80_RES|OPCODE_Z80_SET) n=rExpression SEP_COMMA r=rRegisterZ80                                # instrCB_N_R

  | opcode=OPCODE_Z80_LD ii=rII SEP_COMMA SEP_LPAR nn=rExpression SEP_RPAR          # instrXD_II_Ref_NN // must be above plain nn
  | opcode=OPCODE_Z80_LD ii=rII SEP_COMMA nn=rExpression                            # instrXD_II_NN
  | opcode=OPCODE_Z80_ADD ii=rII SEP_COMMA rp=(REG_BC|REG_DE|REG_IX|REG_IY|REG_SP)  # instrXD_II_RP
  | opcode=OPCODE_Z80_LD SEP_LPAR nn=rExpression SEP_RPAR SEP_COMMA ii=rII          # instrXD_Ref_NN_II
  | opcode=OPCODE_Z80_LD ii=rII_HL SEP_COMMA n=rExpression                          # instrXD_IIHL_N
  | opcode=OPCODE_Z80_LD d=rDisplacement SEP_COMMA n=rExpression                    # instrXD_Ref_II_N_N

  | opcode=OPCODE_Z80_LD ii=rII_HL SEP_COMMA r=rRegisterII                          # instrXD_IIHL_R
  | opcode=OPCODE_Z80_LD r=rRegisterII SEP_COMMA ii=rII_HL                          # instrXD_R_IIHL
  | opcode=OPCODE_Z80_LD d=rDisplacement SEP_COMMA r=rRegister2                     # instrXD_Ref_II_N_R
  | opcode=OPCODE_Z80_LD r=rRegister2 SEP_COMMA d=rDisplacement                     # instrXD_R_Ref_II_N

  | opcode=(OPCODE_Z80_INC|OPCODE_Z80_DEC) d=rDisplacement                              # instrXD_Ref_II_N
  | opcode=(OPCODE_Z80_ADD|OPCODE_Z80_ADC|OPCODE_Z80_SBC) REG_A SEP_COMMA d=rDisplacement   # instrXD_Ref_II_N
  | opcode=(OPCODE_Z80_SUB|OPCODE_Z80_AND|OPCODE_Z80_XOR|OPCODE_Z80_OR|OPCODE_Z80_CP) d=rDisplacement  # instrXD_Ref_II_N

  | opcode=(OPCODE_Z80_INC|OPCODE_Z80_DEC) ii=rII_HL                                    # instrXD_IIHL
  | opcode=(OPCODE_Z80_ADD|OPCODE_Z80_ADC|OPCODE_Z80_SBC) REG_A SEP_COMMA ii=rII_HL         # instrXD_IIHL
  | opcode=(OPCODE_Z80_SUB|OPCODE_Z80_AND|OPCODE_Z80_XOR|OPCODE_Z80_OR|OPCODE_Z80_CP) ii=rII_HL     # instrXD_IIHL

  | opcode=(OPCODE_Z80_INC|OPCODE_Z80_DEC) ii=rII                                       # instrXD_II
  | opcode=(OPCODE_Z80_POP|OPCODE_Z80_PUSH) ii=rII                                      # instrXD_II
  | opcode=OPCODE_Z80_JP SEP_LPAR ii=rII SEP_RPAR                                   # instrXD_II
  | opcode=OPCODE_Z80_LD REG_SP SEP_COMMA ii=rII                                    # instrXD_II
  | opcode=OPCODE_Z80_EX SEP_LPAR REG_SP SEP_RPAR SEP_COMMA ii=rII                  # instrXD_II

  | opcode=OPCODE_Z80_LD SEP_LPAR nn=rExpression SEP_RPAR SEP_COMMA r=(REG_HL|REG_A)  # instrRef_NN_R

  | opcode=OPCODE_Z80_LD rp=REG_HL SEP_COMMA SEP_LPAR nn=rExpression SEP_RPAR       # instrRP_Ref_NN // x=0, z=2, q=1, p=2

  | opcode=OPCODE_Z80_LD r=REG_A SEP_COMMA SEP_LPAR nn=rExpression SEP_RPAR         # instrR_Ref_NN  // x=0, z=2, q=1, p=3

  | opcode=OPCODE_Z80_LD REG_A SEP_COMMA SEP_LPAR rp=(REG_BC|REG_DE) SEP_RPAR       # instrA_Ref_RP // x=0, z=2, q=1, p=rp

  | opcode=OPCODE_Z80_LD SEP_LPAR rp=(REG_BC|REG_DE) SEP_RPAR SEP_COMMA REG_A       # instrRef_RP   // x=0, z=2, q=0, p=rp
  | opcode=OPCODE_Z80_JP SEP_LPAR rp=REG_HL SEP_RPAR                                # instrRef_RP   // x=3, z=1, q=1, p=2
  | opcode=OPCODE_Z80_JP rp=REG_HL                                                  # instrRef_RP   // x=3, z=1, q=1, p=2

  | opcode=OPCODE_Z80_EX SEP_LPAR dst=REG_SP SEP_RPAR SEP_COMMA src=REG_HL          # instrRef_RP_RP // x=3, z=3, y=4

  | opcode=OPCODE_Z80_LD dst=rRegisterZ80 SEP_COMMA src=rRegisterZ80                      # instrR_R      // x=1, y=dst, z=src
  | opcode=OPCODE_Z80_LD r=rRegisterZ80 SEP_COMMA n=rExpression                        # instrR_N      // x=0, z=6, y=r

  | opcode=OPCODE_Z80_JR c=(COND_NZ|COND_Z|COND_NC|COND_C) SEP_COMMA n=rExpression  # instrC_N    // x=0, z=0, y=4..7

  | opcode=OPCODE_Z80_RET c=cCondition                                              # instrC        // x=3, z=0, y=cc

  | opcode=(OPCODE_Z80_JP|OPCODE_Z80_CALL) c=cCondition SEP_COMMA nn=rExpression        # instrC_NN     // x=3, z=2 or 4, y=cc

  | opcode=OPCODE_Z80_LD rp=rRegPair SEP_COMMA nn=rExpression                       # instrRP_NN  // x=0, z=1, q=0, p=rp

  | opcode=OPCODE_Z80_EX dst=REG_AF SEP_COMMA src=REG_AFF                           # instrRP_RP  // x=0, z=0, q=1, p=0
  | opcode=OPCODE_Z80_LD dst=REG_SP SEP_COMMA src=REG_HL                            # instrRP_RP    // x=3, z=1, q=1, p=3
  | opcode=OPCODE_Z80_EX dst=REG_DE SEP_COMMA src=REG_HL                            # instrRP_RP    // x=3, z=3, y=5

  | opcode=(OPCODE_Z80_JP|OPCODE_Z80_CALL) nn=rExpression                               # instrNN       // x=3, z=3 or 5

  | opcode=OPCODE_Z80_DJNZ n=rExpression                                            # instrN      // x=0, z=0, y=2
  | opcode=OPCODE_Z80_JR n=rExpression                                              # instrN      // x=0, z=0, y=3
  | opcode=OPCODE_Z80_OUT SEP_LPAR n=rExpression SEP_RPAR SEP_COMMA REG_A           # instrN        // x=3, z=3, y=2
  | opcode=OPCODE_Z80_IN REG_A SEP_COMMA SEP_LPAR n=rExpression SEP_RPAR            # instrN        // x=3, z=3, y=3
  | opcode=(OPCODE_Z80_ADD|OPCODE_Z80_ADC|OPCODE_Z80_SBC) REG_A SEP_COMMA n=rExpression     # instrN        // x=3, z=6, y=alu
  | opcode=(OPCODE_Z80_SUB|OPCODE_Z80_AND|OPCODE_Z80_XOR|OPCODE_Z80_OR|OPCODE_Z80_CP) n=rExpression # instrN        // x=3, z=6, y=alu
  | opcode=OPCODE_Z80_RST n=rExpression                                             # instrN        // x=3, z=7, y=N/8

  | opcode=OPCODE_Z80_ADD REG_HL SEP_COMMA rp=rRegPair                              # instrRP     // x=0, z=1, q=1, p=rp
  | opcode=(OPCODE_Z80_INC|OPCODE_Z80_DEC) rp=rRegPair                                  # instrRP       // x=0, z=3, q=0 or 1, p=rp

  | opcode=(OPCODE_Z80_POP|OPCODE_Z80_PUSH) rp2=rRegPair2                               # instrRP2      // x=3, z=1 or 5, q=0, p=rp2

  | opcode=(OPCODE_Z80_ADD|OPCODE_Z80_ADC|OPCODE_Z80_SBC) REG_A SEP_COMMA r=rRegisterZ80       # instrR        // x=2, y=alu, z=r
  | opcode=(OPCODE_Z80_SUB|OPCODE_Z80_AND|OPCODE_Z80_XOR|OPCODE_Z80_OR|OPCODE_Z80_CP) r=rRegisterZ80   # instrR        // x=2, y=alu, z=r
  | opcode=(OPCODE_Z80_INC|OPCODE_Z80_DEC) r=rRegisterZ80                                  # instrR        // x=0, z=4 or 5, y=r

  | opcode=(OPCODE_Z80_NOP|OPCODE_Z80_RLCA|OPCODE_Z80_RRCA|OPCODE_Z80_RLA|OPCODE_Z80_RRA|OPCODE_Z80_DAA|OPCODE_Z80_CPL|OPCODE_Z80_SCF|OPCODE_Z80_CCF|OPCODE_Z80_HALT|OPCODE_Z80_RET|OPCODE_Z80_EXX|OPCODE_Z80_DI|OPCODE_Z80_EI)  # instr
  ;

rRegisterZ80: r=(REG_A|REG_B|REG_C|REG_D|REG_E|REG_H|REG_L) | SEP_LPAR r=REG_HL SEP_RPAR;

rRegister2: REG_B | REG_C | REG_D | REG_E | REG_H | REG_L | REG_A;

rRegisterII: REG_B | REG_C | REG_D | REG_E | REG_IXH | REG_IXL | REG_IYH | REG_IYL | REG_A;

rRegPair: REG_BC | REG_DE | REG_HL | REG_SP;

rRegPair2: REG_BC | REG_DE | REG_HL | REG_AF;

cCondition: COND_C | COND_NC | COND_Z | COND_NZ | COND_M | COND_P | COND_PE | COND_PO;

rII: REG_IX | REG_IY;
rII_HL: REG_IXH | REG_IYH | REG_IXL | REG_IYL;

rDisplacement: SEP_LPAR ii=rII op=(OP_ADD|OP_SUBTRACT) n=rExpression SEP_RPAR;

rPseudoCode:
  directive=(PREP_ORG | PREP_DISP) expr=rExpression                                         # pseudoOrg
  | PREP_ENT                                                                               # pseudoEnt
  | id=rRedefinableName PREP_EQU expr=rExpression                                             # pseudoEqu
  | id=rRedefinableName (PREP_VAR|OP_EQUAL) expr=rExpression                                             # pseudoVar
  | PREP_IF expr=rExpression EOL (rLine EOL)* EOL* PREP_ENDIF                              # pseudoIf
  | id=ID_IDENTIFIER PREP_MACRO params=rMacroParameters? EOL (rLine EOL)* EOL* PREP_ENDM   # pseudoMacroDef
  | id=ID_IDENTIFIER args=rMacroArguments?                                                 # pseudoMacroCall
  | PREP_INCLUDE filename=INCLUDE_PATH                                      # pseudoInclude
  | PREP_SAVE format=ID_IDENTIFIER filename=(LIT_STRING_1|LIT_STRING_2) SEP_COMMA rExpression (SEP_COMMA rExpression)* # pseudoSave
  | PREP_ASSERT expr=rExpression (comma=SEP_COMMA (~EOL)*)?                       # pseudoAssert
  | PREP_REPEAT count=rExpression (SEP_COMMA counter=rRedefinableName)? EOL (rLine EOL)* EOL* PREP_ENDREP                       # pseudoRepeat
  ;

// Outside of instructions, names of registers can name constants and variables
rRedefinableName:
  ID_IDENTIFIER
  | REG_A | REG_B | REG_C | REG_D | REG_E | REG_H | REG_L | REG_M | REG_PSW | REG_SP
  | REG_IX | REG_IXH | REG_IXL | REG_IY | REG_IYH | REG_IYL | REG_BC | REG_DE | REG_HL | REG_AF | REG_AFF | REG_I | REG_R
  ;

rMacroParameters:
  ID_IDENTIFIER (SEP_COMMA ID_IDENTIFIER)*
  ;

rMacroArguments:
  rExpression (SEP_COMMA rExpression)*
  ;

rData:
  PREP_DB rDBdata (SEP_COMMA rDBdata)*    # dataDB
  | PREP_DW rDWdata (SEP_COMMA rDWdata)*  # dataDW
  | PREP_DS data=rExpression (SEP_COMMA rDSInitializer)*      # dataDS
  | PREP_ALIGN (boundary=rExpression (SEP_COMMA fill=rExpression)?)? # dataAlign
  | PREP_INCBIN filename=(BINARY_QUOTED|BINARY_ANGLE|BINARY_BARE) (OP_CONCAT filenameParts+=(BINARY_QUOTED|BINARY_ANGLE|BINARY_BARE))* (SEP_COMMA (offset=rExpression (SEP_COMMA length=rExpression)? | SEP_COMMA length=rExpression))?                            # dataIncbin
  ;

rDSInitializer:
  rDSString (OP_CONCAT rDSString)*
  | expr=rExpression
  ;

rDSString:
  text=(LIT_STRING_1|LIT_STRING_2|LIT_DS_STRING_1|LIT_DS_STRING_2)
  ;

rDBdata:
  expr=rExpression
  | i8080=rInstruction8080OneByte
  | z80=rInstructionZ80
  ;

rDWdata:
  expr=rExpression
  ;

rExpression:
 SEP_LPAR expr=rExpression SEP_RPAR                                                              # exprParens
 | <assoc=right> unaryop=(OP_ADD|OP_SUBTRACT|OP_NOT|OP_NOT_2) expr=rExpression                   # exprUnary
 | <assoc=left> expr1=rExpression op=(OP_MULTIPLY|OP_DIVIDE|OP_MOD|OP_MOD_2) expr2=rExpression   # exprInfix
 | <assoc=left> expr1=rExpression op=(OP_ADD|OP_SUBTRACT) expr2=rExpression                      # exprInfix
 | <assoc=left> expr1=rExpression op=(OP_SHL|OP_SHR|OP_SHR_2|OP_SHL_2) expr2=rExpression         # exprInfix
 | <assoc=right> expr1=rExpression op=(OP_GT|OP_GTE|OP_LT|OP_LTE) expr2=rExpression              # exprInfix
 | <assoc=right> expr1=rExpression op=(OP_EQUAL|OP_EQUAL_2|OP_NOT_EQUAL) expr2=rExpression                                 # exprInfix
 | <assoc=left> expr1=rExpression op=(OP_AND|OP_AND_2) expr2=rExpression                                    # exprInfix
 | <assoc=left> expr1=rExpression op=(OP_XOR|OP_XOR_2) expr2=rExpression                                    # exprInfix
 | <assoc=left> expr1=rExpression op=(OP_OR|OP_OR_2) expr2=rExpression                                     # exprInfix
 | num=LIT_NUMBER                                                                                # exprDec
 | num=LIT_HEXNUMBER_1                                                                           # exprHex1
 | num=LIT_HEXNUMBER_2                                                                           # exprHex2
 | num=LIT_OCTNUMBER                                                                             # exprOct
 | num=LIT_BINNUMBER                                                                             # exprBin
 | PREP_ADDR                                                                                     # exprCurrentAddress
 | id=ID_IDENTIFIER # exprId
 | str=(LIT_STRING_1|LIT_STRING_2)                                                               # exprString
 ;
