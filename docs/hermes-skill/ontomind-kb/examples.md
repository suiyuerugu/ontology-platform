# 使用示例

本文档提供 Hermes 与 OntoMind 知识库交互的具体示例。

## 1. 基础查询

### 查看可用本体

```
用户: 知识库中有什么本体？

Hermes: [调用 list_ontologies 工具]

当前知识库中有以下本体：

| 本体 ID | 三元组数量 |
|---------|-----------|
| product_ontology | 12,345 |
| customer_ontology | 5,678 |

共 2 个本体。
```

### 查看本体结构

```
用户: product_ontology 这个本体有什么内容？

Hermes: [调用 get_ontology_schema 工具]

## 本体结构: product_ontology

### 类 (15)
- **Product** (`:Product`) - 产品基类
- **Electronics** (`:Electronics`) - 电子产品
- **Clothing** (`:Clothing`) - 服装产品
- **Category** (`:Category`) - 产品分类
...

### 属性 (20)
- **hasPrice** (`:hasPrice`) [Product → xsd:decimal] - 价格
- **hasCategory** (`:hasCategory`) [Product → Category] - 分类
...
```

## 2. 概念搜索

```
用户: 搜索与"价格"相关的概念

Hermes: [调用 search_concepts 工具]

## 概念搜索结果: "价格"

1. **Price**
   - IRI: `http://example.org/ontology#Price`
   - 描述: 表示产品价格的属性

2. **DiscountPrice**
   - IRI: `http://example.org/ontology#DiscountPrice`
   - 描述: 折扣价格

共找到 2 个匹配概念。
```

## 3. SPARQL 查询

### 查询所有产品

```
用户: 查询所有产品的名称和价格

Hermes: [调用 sparql_query 工具]

## SPARQL 查询结果

共 25 条结果

| name | price |
|------|-------|
| iPhone 15 | 6999 |
| MacBook Pro | 12999 |
| iPad Air | 4799 |
...
```

### 复杂查询 - 关联查询

```
用户: 查询所有电子产品及其所属分类

Hermes: [构造 SPARQL 查询]

```sparql
PREFIX : <http://example.org/ontology#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
SELECT ?product ?name ?categoryName WHERE {
  ?product a :Electronics .
  ?product rdfs:label ?name .
  ?product :hasCategory ?category .
  ?category rdfs:label ?categoryName .
}
ORDER BY ?name
LIMIT 50
```

## 4. 类层次结构

```
用户: Product 类的层次结构是什么？

Hermes: [调用 get_class_hierarchy 工具]

## 类层次结构: Product

**IRI**: `http://example.org/ontology#Product`

### 父类
*无父类（顶层类）*

### 子类
- Electronics (`:Electronics`)
- Clothing (`:Clothing`)
- Food (`:Food`)
- Furniture (`:Furniture`)
```

## 5. 实例查询

```
用户: 列出所有电子产品实例

Hermes: [调用 get_individuals 工具]

## 类实例列表

**类**: Electronics

1. **iPhone 15 Pro**
   - IRI: `http://example.org/data/iphone-15-pro`

2. **MacBook Air M3**
   - IRI: `http://example.org/data/macbook-air-m3`

3. **iPad Pro**
   - IRI: `http://example.org/data/ipad-pro`

共 15 条结果，当前显示第 1-3 条
```

## 6. 实例详情

```
用户: 查看 iPhone 15 Pro 的详细信息

Hermes: [调用 get_individual_details 工具]

## 实例详情

**IRI**: `http://example.org/data/iphone-15-pro`

### 属性值

| 属性 | 值 |
|------|-----|
| label | iPhone 15 Pro |
| hasPrice | 8999 |
| hasCategory | 智能手机 |
| hasManufacturer | Apple |
| releaseDate | 2023-09-22 |
| hasWeight | 221g |
...
```

## 7. 统计信息

```
用户: product_ontology 有多少数据？

Hermes: [调用 get_statistics 工具]

## 本体统计信息

**本体 ID**: product_ontology

| 指标 | 数量 |
|------|------|
| 三元组总数 | 12,345 |
| 类数量 | 15 |
| 属性数量 | 20 |
| 实例数量 | 1,234 |
```

## 8. 综合场景

### 场景：分析产品分类

```
用户: 帮我分析一下产品的分类体系

Hermes:
1. [调用 get_ontology_schema 获取分类类]
2. [调用 get_class_hierarchy 获取分类层次]
3. [调用 get_individuals 获取分类实例]

## 产品分类分析

### 分类层次
- Category (根分类)
  - ElectronicsCategory (电子产品分类)
    - SmartphoneCategory
    - LaptopCategory
  - ClothingCategory (服装分类)
    - MenClothing
    - WomenClothing

### 分类统计
- 智能手机分类下有 45 个产品
- 笔记本电脑分类下有 32 个产品
- 服装分类下有 128 个产品

### 建议
电子产品分类结构清晰，服装分类较为扁平，可以考虑细分。
```
