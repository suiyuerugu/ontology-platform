package com.ontomind.common.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * TTL/Turtle 语法修复工具
 * 修复AI生成的TTL文件中的常见语法错误，特别是SWRL规则和中文IRI问题
 */
public class TtlSyntaxFixer {

    private static final Logger log = LoggerFactory.getLogger(TtlSyntaxFixer.class);

    /**
     * 修复TTL内容中的所有已知语法问题
     * 包括：SWRL AtomList声明、rdf:first/rest混合语法、swrl:arguments格式、中文IRI、SWRL变量声明
     */
    public static String fixAll(String ttlContent) {
        if (ttlContent == null || ttlContent.isEmpty()) {
            return ttlContent;
        }
        String result = ttlContent;
        boolean modified = false;

        // 修复1：移除集合括号内的 "a swrl:AtomList ;" 声明
        String before1 = result;
        result = result.replaceAll("\\(\\s*a\\s+swrl:AtomList\\s*;", "(");
        result = result.replaceAll("\\(\\s*rdf:type\\s+swrl:AtomList\\s*;", "(");
        if (!result.equals(before1)) modified = true;

        // 修复2：修复 [ rdf:type rdf:nil ] → rdf:nil
        String before2 = result;
        result = result.replaceAll("\\[\\s*rdf:type\\s+rdf:nil\\s*\\]", "rdf:nil");
        result = result.replaceAll("swrl:rest\\s+\\[\\s*rdf:type\\s+rdf:nil\\s*\\]", "swrl:rest rdf:nil");
        result = result.replaceAll("rdf:rest\\s+\\[\\s*rdf:type\\s+rdf:nil\\s*\\]", "rdf:rest rdf:nil");
        if (!result.equals(before2)) modified = true;

        // 修复3：处理 ( rdf:first [ a swrl:ClassAtom ; ... ] ; rdf:rest (...) ) 格式
        String before3 = result;
        result = fixSwrlCollectionSyntax(result);
        if (!result.equals(before3)) modified = true;

        // 修复4：修复 swrl:arguments 的非法语法
        String before4 = result;
        result = fixSwrlArgumentsSyntax(result);
        if (!result.equals(before4)) modified = true;

        // 修复5：修复中文IRI本地名 — Protégé/OWL API对中文IRI支持不佳
        String before5 = result;
        result = fixChineseIriLocalNames(result);
        if (!result.equals(before5)) modified = true;

        // 修复6：为SWRL规则中使用的变量添加声明
        String before6 = result;
        result = addSwrlVariableDeclarations(result);
        if (!result.equals(before6)) modified = true;

        if (modified) {
            log.info("TTL语法修复: 已修复SWRL语法、中文IRI和变量声明等问题");
        }

        return result;
    }

    /**
     * 修复中文IRI本地名
     * Protégé/OWL API对中文IRI支持不佳，会导致个体无法识别
     * 策略：将包含中文的本地名替换为英文标识符（优先使用rdfs:label的拼音/翻译映射，否则使用编号），
     *       在rdfs:label中保留原始中文名
     */
    private static String fixChineseIriLocalNames(String ttlContent) {
        if (ttlContent == null || ttlContent.isEmpty()) {
            return ttlContent;
        }

        // 检测是否存在中文IRI本地名：匹配 :后面紧跟中文字符的模式
        Pattern chineseIriPattern = Pattern.compile(
            ":(\\p{script=Han}[\\w\\u4e00-\\u9fff]*)");
        Matcher matcher = chineseIriPattern.matcher(ttlContent);

        // 收集所有中文本地名及其类型
        LinkedHashMap<String, String> chineseToEnglish = new LinkedHashMap<>();
        int individualCounter = 0;
        int classCounter = 0;
        int propertyCounter = 0;
        int otherCounter = 0;

        while (matcher.find()) {
            String chineseName = matcher.group(1);
            if (!chineseToEnglish.containsKey(chineseName)) {
                String fullName = ":" + chineseName;
                if (ttlContent.contains(fullName + " a owl:Class") ||
                    ttlContent.contains(fullName + " rdf:type owl:Class")) {
                    classCounter++;
                    chineseToEnglish.put(chineseName, "Class_" + classCounter);
                } else if (ttlContent.contains(fullName + " a owl:DatatypeProperty") ||
                           ttlContent.contains(fullName + " a owl:ObjectProperty") ||
                           ttlContent.contains(fullName + " rdf:type owl:DatatypeProperty") ||
                           ttlContent.contains(fullName + " rdf:type owl:ObjectProperty")) {
                    propertyCounter++;
                    chineseToEnglish.put(chineseName, "Property_" + propertyCounter);
                } else if (ttlContent.contains(fullName + " a owl:NamedIndividual") ||
                           ttlContent.contains(fullName + " rdf:type owl:NamedIndividual")) {
                    individualCounter++;
                    // 为个体生成更有语义的英文名：尝试从rdfs:label提取翻译映射
                    String englishName = generateEnglishIriName(chineseName, "Individual", individualCounter, ttlContent);
                    chineseToEnglish.put(chineseName, englishName);
                } else {
                    otherCounter++;
                    chineseToEnglish.put(chineseName, "Resource_" + otherCounter);
                }
            }
        }

        if (chineseToEnglish.isEmpty()) {
            return ttlContent;
        }

        // 执行替换：将所有 :中文名 替换为 :英文名
        String result = ttlContent;
        for (Map.Entry<String, String> entry : chineseToEnglish.entrySet()) {
            String chineseName = entry.getKey();
            String englishName = entry.getValue();
            // 替换所有 :中文名 的出现（作为IRI本地名）
            // 匹配 :中文名 后面跟着空白、分号、逗号、句点、右括号、右方括号
            result = result.replaceAll(":" + Pattern.quote(chineseName) + "(?=[\\s;,.\\]\\)])",
                                       ":" + englishName);
            // 也处理 :中文名 出现在行首或独立位置
            result = result.replaceAll(":" + Pattern.quote(chineseName) + "$",
                                       ":" + englishName);
        }

        log.info("中文IRI修复: 已将{}个中文本地名替换为英文名: {}", chineseToEnglish.size(), chineseToEnglish);

        return result;
    }

    /**
     * 为中文IRI生成英文替代名
     * 使用常见的中文-英文映射表，如果没有匹配则使用编号
     */
    private static String generateEnglishIriName(String chineseName, String prefix, int counter, String ttlContent) {
        // 常见进出口贸易术语中英文映射
        Map<String, String> translationMap = new HashMap<>();
        // 结算产品
        translationMap.put("汇入汇款", "InwardRemittance");
        translationMap.put("汇出汇款", "OutwardRemittance");
        translationMap.put("工银e秒达", "ICBCeQuickPay");
        translationMap.put("出口跟单托收", "ExportDocumentaryCollection");
        translationMap.put("出口信用证", "ExportLetterOfCredit");
        translationMap.put("进口跟单代收", "ImportDocumentaryCollection");
        translationMap.put("进口信用证", "ImportLetterOfCredit");
        // 融资产品
        translationMap.put("打包贷款", "PackingLoan");
        translationMap.put("出口订单融资", "ExportOrderFinance");
        translationMap.put("出口发票融资", "ExportInvoiceFinance");
        translationMap.put("出口押汇与贴现", "ExportBillPurchaseAndDiscount");
        translationMap.put("出口押汇", "ExportBillPurchase");
        translationMap.put("国际福费廷", "InternationalForfaiting");
        translationMap.put("出口保理融资", "ExportFactoringFinance");
        translationMap.put("短期出口信用保险项下贸易融资", "ShortTermExportCreditInsuranceFinance");
        translationMap.put("进口预付货款融资", "ImportPrepaymentFinance");
        translationMap.put("进口TT融资", "ImportTTFinance");
        translationMap.put("进口押汇", "ImportBillPurchase");
        translationMap.put("服务贸易对外应付款融资", "ServiceTradePayableFinance");
        // 担保产品
        translationMap.put("对外担保", "ExternalGuarantee");
        translationMap.put("对外担保_进口", "ExternalGuaranteeImport");
        // 类
        translationMap.put("贸易产品", "TradeProduct");
        translationMap.put("结算类产品", "SettlementProduct");
        translationMap.put("融资类产品", "FinancingProduct");
        translationMap.put("担保类产品", "GuaranteeProduct");
        translationMap.put("客户", "Customer");
        translationMap.put("出口商", "Exporter");
        translationMap.put("进口商", "Importer");
        translationMap.put("贸易阶段", "TradeStage");
        translationMap.put("结算方式", "SettlementMethod");

        String englishName = translationMap.get(chineseName);
        if (englishName != null) {
            return englishName;
        }

        // 没有映射则使用编号
        return prefix + "_" + counter;
    }

    /**
     * 为SWRL规则中使用的变量添加 swrl:Variable 声明
     */
    private static String addSwrlVariableDeclarations(String ttlContent) {
        if (ttlContent == null || !ttlContent.contains("swrl:Imp")) {
            return ttlContent;
        }

        Set<String> variables = new LinkedHashSet<>();
        Pattern varPattern = Pattern.compile("swrl:argument[12]\\s+:(\\w+)");
        Matcher varMatcher = varPattern.matcher(ttlContent);
        while (varMatcher.find()) {
            String varName = varMatcher.group(1);
            if (!varName.equals("ClassAtom") && !varName.equals("DatavaluedPropertyAtom") &&
                !varName.equals("ObjectPropertyAtom") && !varName.equals("BuiltinAtom") &&
                !varName.equals("IndividualPropertyAtom") && !varName.equals("Imp")) {
                variables.add(varName);
            }
        }

        if (variables.isEmpty()) {
            return ttlContent;
        }

        Set<String> existingDeclarations = new HashSet<>();
        Pattern existingPattern = Pattern.compile(":(\\w+)\\s+a\\s+swrl:Variable");
        Matcher existingMatcher = existingPattern.matcher(ttlContent);
        while (existingMatcher.find()) {
            existingDeclarations.add(existingMatcher.group(1));
        }

        List<String> newDeclarations = new ArrayList<>();
        for (String varName : variables) {
            if (!existingDeclarations.contains(varName)) {
                newDeclarations.add(":" + varName + " a swrl:Variable .");
            }
        }

        if (newDeclarations.isEmpty()) {
            return ttlContent;
        }

        String declarationBlock = "\n# ===== SWRL 变量声明 =====\n" +
            String.join("\n", newDeclarations) + "\n\n";

        int rulePos = ttlContent.indexOf(":Rule1 a swrl:Imp");
        if (rulePos == -1) {
            Pattern ruleStartPattern = Pattern.compile(":[\\w:]+\\s+a\\s+swrl:Imp");
            Matcher ruleStartMatcher = ruleStartPattern.matcher(ttlContent);
            if (ruleStartMatcher.find()) {
                rulePos = ruleStartMatcher.start();
            }
        }

        if (rulePos == -1) {
            int swrlCommentPos = ttlContent.indexOf("SWRL");
            if (swrlCommentPos > 0) {
                int lineStart = ttlContent.lastIndexOf('\n', swrlCommentPos) + 1;
                return ttlContent.substring(0, lineStart) + declarationBlock + ttlContent.substring(lineStart);
            }
            return ttlContent + "\n" + declarationBlock;
        }

        return ttlContent.substring(0, rulePos) + declarationBlock + ttlContent.substring(rulePos);
    }

    /**
     * 修复 swrl:arguments 的非法语法
     */
    private static String fixSwrlArgumentsSyntax(String ttlContent) {
        if (ttlContent == null || !ttlContent.contains("swrl:arguments")) {
            return ttlContent;
        }

        Pattern pattern = Pattern.compile("swrl:arguments\\s+(?!\\()(.+?)(?=\\s*[\\];])");
        Matcher matcher = pattern.matcher(ttlContent);
        StringBuffer sb = new StringBuffer();
        boolean modified = false;

        while (matcher.find()) {
            String args = matcher.group(1).trim();
            if (args.startsWith("(")) {
                continue;
            }
            String replacement = "swrl:arguments ( " + args + " )";
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            modified = true;
        }
        matcher.appendTail(sb);

        if (modified) {
            log.info("SWRL swrl:arguments语法修复: 已将非集合格式的arguments转为RDF集合格式");
        }

        return sb.toString();
    }

    /**
     * 修复SWRL规则中 swrl:body/swrl:head 后面的 ( rdf:first [...] ; rdf:rest (...) ) 混合格式
     * 将其转换为纯集合语法 ( [...] [...] )
     */
    private static String fixSwrlCollectionSyntax(String ttlContent) {
        StringBuilder result = new StringBuilder();
        int i = 0;
        int len = ttlContent.length();

        while (i < len) {
            int bodyIdx = ttlContent.indexOf("swrl:body", i);
            int headIdx = ttlContent.indexOf("swrl:head", i);

            int nextSwrl = -1;
            if (bodyIdx >= 0 && (headIdx < 0 || bodyIdx <= headIdx)) {
                nextSwrl = bodyIdx;
            } else if (headIdx >= 0) {
                nextSwrl = headIdx;
            }

            if (nextSwrl < 0) {
                result.append(ttlContent.substring(i));
                break;
            }

            result.append(ttlContent.substring(i, nextSwrl));

            int parenStart = ttlContent.indexOf('(', nextSwrl + 9);
            if (parenStart < 0) {
                result.append(ttlContent.substring(nextSwrl));
                break;
            }

            int parenEnd = findMatchingParen(ttlContent, parenStart);
            if (parenEnd < 0) {
                result.append(ttlContent.substring(nextSwrl));
                break;
            }

            String content = ttlContent.substring(parenStart, parenEnd + 1);

            if (content.contains("rdf:first") || content.contains("rdf:rest")) {
                List<String> atoms = extractAtomsFromFirstRest(content);
                if (!atoms.isEmpty()) {
                    result.append(ttlContent, nextSwrl, parenStart);
                    result.append("( ");
                    result.append(String.join(" ", atoms));
                    result.append(" )");
                    i = parenEnd + 1;
                    continue;
                }
            }

            result.append(ttlContent, nextSwrl, parenEnd + 1);
            i = parenEnd + 1;
        }

        return result.toString();
    }

    private static int findMatchingParen(String s, int start) {
        int depth = 0;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private static List<String> extractAtomsFromFirstRest(String content) {
        List<String> atoms = new ArrayList<>();
        // 从 rdf:first [ ... ] 中提取原子
        Pattern firstPattern = Pattern.compile("rdf:first\\s+(\\[.*?\\])");
        Matcher firstMatcher = firstPattern.matcher(content);
        while (firstMatcher.find()) {
            atoms.add(firstMatcher.group(1));
        }
        // 如果没有 rdf:first，尝试直接提取 [ a swrl:... ] 原子
        if (atoms.isEmpty()) {
            Pattern atomPattern = Pattern.compile("(\\[\\s*a\\s+swrl:\\w+Atom[^\\]]*\\])");
            Matcher atomMatcher = atomPattern.matcher(content);
            while (atomMatcher.find()) {
                atoms.add(atomMatcher.group(1));
            }
        }
        return atoms;
    }
}
