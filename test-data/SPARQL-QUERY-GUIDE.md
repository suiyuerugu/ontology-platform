# OntoMind 供应链本体 — SPARQL 查询参考手册

> 前缀定义（所有查询共用）：
> ```
> PREFIX : <http://ontomind.org/supply-chain#>
> PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
> PREFIX owl: <http://www.w3.org/2002/07/owl#>
> PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>
> ```
>
> 查询端点：`POST /api/v1/ontologies/{ontologyId}/sparql`
> 本体 ID：`b9b418f2-a8cf-4d00-adc0-50ad3560dde6`

---

## 一、基础查询 — 单实体浏览

### 1.1 列出所有供应商及信用评级

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?name ?rating ?address ?phone
WHERE {
  ?s a :Supplier ;
     :name ?name ;
     :creditRating ?rating .
  OPTIONAL { ?s :address ?address . }
  OPTIONAL { ?s :contactPhone ?phone . }
}
ORDER BY ?rating
```

### 1.2 列出所有成品产品（按价格排序）

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?productName ?category ?price ?spec
WHERE {
  ?p a :FinishedGoods ;
     :productName ?productName ;
     :category ?category ;
     :price ?price .
  OPTIONAL { ?p :specification ?spec . }
}
ORDER BY DESC(?price)
```

### 1.3 列出所有仓库（按面积排序）

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?location ?area
WHERE {
  ?w a :Warehouse ;
     :warehouseLocation ?location ;
     :warehouseArea ?area .
}
ORDER BY DESC(?area)
```

### 1.4 列出所有物流路线

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?routeName ?origin ?destination ?mode
WHERE {
  ?r a :LogisticsRoute ;
     :routeName ?routeName ;
     :origin ?origin ;
     :destination ?destination ;
     :transportMode ?mode .
}
ORDER BY ?mode
```

---

## 二、关联查询 — 跨实体关系

### 2.1 供应商→下游企业（供应链上下游关系）

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?supplier ?rating ?customer
WHERE {
  ?s a :Supplier ;
     :name ?supplier ;
     :creditRating ?rating ;
     :suppliesTo ?c .
  ?c :name ?customer .
}
ORDER BY ?supplier
```

### 2.2 供应商及其供应产品

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?supplier ?productName ?category ?price
WHERE {
  ?s a :Supplier ;
     :name ?supplier ;
     :supplies ?p .
  ?p :productName ?productName ;
     :category ?category ;
     :price ?price .
}
ORDER BY ?supplier ?category
```

### 2.3 制造商及其生产的产品

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?manufacturer ?productName ?category ?price
WHERE {
  ?m a :Manufacturer ;
     :name ?manufacturer ;
     :manufactures ?p .
  ?p :productName ?productName ;
     :category ?category ;
     :price ?price .
}
ORDER BY ?manufacturer ?category
```

### 2.4 产品库存状态（多表关联：产品→库存→仓库）

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?product ?stock ?safe ?warehouse ?status
WHERE {
  ?inv a :Inventory ;
       :holdsProduct ?p ;
       :stockQuantity ?stock ;
       :safetyStock ?safe .
  ?p :productName ?product .
  ?w a :Warehouse ;
     :stores ?inv ;
     :warehouseLocation ?warehouse .
  BIND(
    IF(?stock < ?safe, "⚠库存不足",
       IF(?stock < ?safe * 2, "⚠低库存", "✅正常"))
    AS ?status
  )
}
ORDER BY ?warehouse
```

### 2.5 订单详情（关联客户和产品）

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?orderLabel ?custName ?productName ?amount ?status ?delivery
WHERE {
  ?order a :Order ;
         rdfs:label ?orderLabel ;
         :totalAmount ?amount ;
         :orderStatus ?status ;
         :deliveryDate ?delivery ;
         :containsProduct ?prod .
  ?prod :productName ?productName .
  ?cust :places ?order ;
         :name ?custName .
}
ORDER BY DESC(?delivery)
LIMIT 20
```

---

## 三、多跳追溯 — BOM物料清单 / 供应链全链路

### 3.1 三跳BOM追溯：供应商→原材料→零部件→制造商

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?supplier ?material ?component ?mfr
WHERE {
  ?sup a :Supplier ;
       :name ?supplier ;
       :supplies ?mat .
  ?mat a :RawMaterial ;
       :productName ?material .
  ?com a :Component ;
       :usesMaterial ?mat ;
       :productName ?component .
  ?m a :Manufacturer ;
     :manufactures ?com ;
     :name ?mfr .
}
```

### 3.2 四跳物流追溯：订单→运输单→物流公司→路线

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?orderLabel ?shipDate ?shipStatus ?logistics ?routeName ?mode
WHERE {
  ?order rdfs:label ?orderLabel .
  ?ship a :Shipment ;
        :shipmentFor ?order ;
        :shipmentDate ?shipDate ;
        :shipmentStatus ?shipStatus ;
        :followsRoute ?route .
  ?route :routeName ?routeName ;
         :transportMode ?mode .
  ?log a :LogisticsProvider ;
       :delivers ?ship ;
       :name ?logistics .
}
ORDER BY ?shipDate
```

### 3.3 支付→订单→客户追溯

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?payer ?paymentDate ?amount ?method ?orderLabel
WHERE {
  ?pay a :Payment ;
       :paymentDate ?paymentDate ;
       :paymentAmount ?amount ;
       :paymentMethod ?method ;
       :paymentFor ?order .
  ?order rdfs:label ?orderLabel .
  ?payer :makesPayment ?pay ;
         :name ?payer .
}
ORDER BY DESC(?paymentDate)
```

### 3.4 合同→订单→产品完整追溯

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?contractLabel ?contractAmount ?party1 ?party2 ?orderLabel ?status
WHERE {
  ?contract a :Contract ;
            rdfs:label ?contractLabel ;
            :contractAmount ?contractAmount .
  ?party1 :signs ?contract ; :name ?party1 .
  ?party2 :signs ?contract ; :name ?party2 .
  FILTER(?party1 < ?party2)   # 避免重复行
  OPTIONAL {
    ?contract :contractFor ?order .
    ?order rdfs:label ?orderLabel ;
           :orderStatus ?status .
  }
}
ORDER BY DESC(?contractAmount)
```

### 3.5 质检→产品→库存完整追溯

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?checkDate ?result ?passRate ?product ?stock ?safe
WHERE {
  ?qc a :QualityCheck ;
      :checkDate ?checkDate ;
      :checkResult ?result ;
      :passRate ?passRate ;
      :inspects ?prod .
  ?prod :productName ?product .
  OPTIONAL {
    ?inv :holdsProduct ?prod ;
         :stockQuantity ?stock ;
         :safetyStock ?safe .
  }
}
ORDER BY ?checkDate
```

---

## 四、聚合分析 — COUNT / SUM / AVG / GROUP BY

### 4.1 各类实体实例数量统计

```sparql
PREFIX : <http://ontomind.org/supply-chain#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>

SELECT ?className (COUNT(?ind) AS ?count)
WHERE {
  ?ind a ?class .
  ?class rdfs:label ?className .
}
GROUP BY ?className
ORDER BY DESC(?count)
```

### 4.2 各信用评级供应商数量

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?rating (COUNT(?s) AS ?count) (GROUP_CONCAT(?name; separator=", ") AS ?companies)
WHERE {
  ?s a :Supplier ;
     :creditRating ?rating ;
     :name ?name .
}
GROUP BY ?rating
ORDER BY DESC(?count)
```

### 4.3 各产品类别平均价格

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?category (COUNT(?p) AS ?productCount) (ROUND(AVG(?price)) AS ?avgPrice) (MIN(?price) AS ?minPrice) (MAX(?price) AS ?maxPrice)
WHERE {
  ?p a :Product ;
     :category ?category ;
     :price ?price .
}
GROUP BY ?category
ORDER BY DESC(?productCount)
```

### 4.4 各仓库库存总价值（库存量 × 单价）

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?warehouse (SUM(?stock * ?price) AS ?totalValue) (COUNT(?inv) AS ?productTypes)
WHERE {
  ?w a :Warehouse ;
     :warehouseLocation ?warehouse ;
     :stores ?inv .
  ?inv :holdsProduct ?p ;
       :stockQuantity ?stock .
  ?p :price ?price .
}
GROUP BY ?warehouse
ORDER BY DESC(?totalValue)
```

### 4.5 各物流公司运输统计

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?logistics (COUNT(?ship) AS ?shipments) (SUM(?weight) AS ?totalWeight) (SUM(?volume) AS ?totalVolume)
WHERE {
  ?l a :LogisticsProvider ;
     :name ?logistics ;
     :delivers ?ship .
  ?ship :weight ?weight ;
        :volume ?volume .
}
GROUP BY ?logistics
ORDER BY DESC(?shipments)
```

### 4.6 各订单状态统计及金额汇总

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?status (COUNT(?order) AS ?count) (SUM(?amount) AS ?totalAmount) (ROUND(AVG(?amount)) AS ?avgAmount)
WHERE {
  ?order a :Order ;
         :orderStatus ?status ;
         :totalAmount ?amount .
}
GROUP BY ?status
ORDER BY ?count
```

---

## 五、条件筛选 — FILTER / 告警分析

### 5.1 低库存告警（库存 < 安全库存）

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?product ?stock ?safe (?safe - ?stock AS ?gap) ?warehouse
WHERE {
  ?inv a :Inventory ;
       :holdsProduct ?p ;
       :stockQuantity ?stock ;
       :safetyStock ?safe .
  ?p :productName ?product .
  ?w a :Warehouse ;
     :stores ?inv ;
     :warehouseLocation ?warehouse .
  FILTER(?stock < ?safe)
}
ORDER BY DESC(?gap)
```

### 5.2 高风险供应商（信用BBB及以下）

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?name ?rating ?address ?phone
WHERE {
  ?s a :Supplier ;
     :name ?name ;
     :creditRating ?rating .
  OPTIONAL { ?s :address ?address . }
  OPTIONAL { ?s :contactPhone ?phone . }
  FILTER(?rating IN ("BBB", "BB", "B", "CCC", "CC", "C", "D"))
}
```

### 5.3 未完成订单（状态非"已完成"且已过交付日期）

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?orderLabel ?status ?delivery ?custName ?amount
WHERE {
  ?order a :Order ;
         rdfs:label ?orderLabel ;
         :orderStatus ?status ;
         :deliveryDate ?delivery ;
         :totalAmount ?amount .
  ?cust :places ?order ;
         :name ?custName .
  FILTER(?status != "已完成")
}
ORDER BY ?delivery
```

### 5.4 高价值订单（金额 > ¥10,000,000）

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?orderLabel ?amount ?status ?custName
WHERE {
  ?order rdfs:label ?orderLabel ;
         :totalAmount ?amount ;
         :orderStatus ?status .
  ?cust :places ?order ;
         :name ?custName .
  FILTER(?amount > 10000000)
}
ORDER BY DESC(?amount)
```

### 5.5 质检不合格/待复检产品

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?checkDate ?product ?result ?passRate
WHERE {
  ?qc a :QualityCheck ;
      :checkDate ?checkDate ;
      :checkResult ?result ;
      :passRate ?passRate ;
      :inspects ?prod .
  ?prod :productName ?product .
  FILTER(?result != "合格" || ?passRate < 0.99)
}
ORDER BY ?checkDate
```

---

## 六、生产计划与合同分析

### 6.1 7月生产计划概览

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?product ?plannedQty ?startDate ?endDate ?mfrName
WHERE {
  ?pp a :ProductionPlan ;
      :plannedQuantity ?plannedQty ;
      :plannedStartDate ?startDate ;
      :plannedEndDate ?endDate ;
      :scheduledFor ?fg .
  ?fg :productName ?product .
  ?m a :Manufacturer ;
     :manufactures ?fg ;
     :name ?mfrName .
}
ORDER BY DESC(?plannedQty)
```

### 6.2 合同金额Top5

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?contractLabel ?contractAmount ?contractDate ?partyA ?partyB
WHERE {
  ?c a :Contract ;
     rdfs:label ?contractLabel ;
     :contractAmount ?contractAmount ;
     :contractDate ?contractDate .
  ?a :signs ?c ; :name ?partyA .
  ?b :signs ?c ; :name ?partyB .
  FILTER(?partyA < ?partyB)
}
ORDER BY DESC(?contractAmount)
LIMIT 5
```

---

## 七、供应链归属查询

### 7.1 各供应链成员企业（某条供应链的所有公司）

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?scName ?companyName ?companyType
WHERE {
  ?sc a :SupplyChain ;
      rdfs:label ?scName .
  ?c a :Company ;
     :partOf ?sc ;
     :name ?companyName .
  ?c a ?type .
  FILTER(?type != owl:NamedIndividual)
  BIND(STRAFTER(STR(?type), "#") AS ?companyType)
}
ORDER BY ?scName ?companyType
```

### 7.2 供应链上下游完整视图

```sparql
PREFIX : <http://ontomind.org/supply-chain#>

SELECT ?scName ?supplier ?manufacturer ?distributor ?retailer
WHERE {
  ?sc a :SupplyChain ; rdfs:label ?scName .
  OPTIONAL { ?s a :Supplier ; :partOf ?sc ; :name ?supplier . }
  OPTIONAL { ?m a :Manufacturer ; :partOf ?sc ; :name ?manufacturer . }
  OPTIONAL { ?d a :Distributor ; :partOf ?sc ; :name ?distributor . }
  OPTIONAL { ?r a :Retailer ; :partOf ?sc ; :name ?retailer . }
}
ORDER BY ?scName
```

---

## 八、快速测试 — 复制即用

以下查询可直接在 OntoMind 本体详情页的 SPARQL 查询框中粘贴执行：

### 测试 1：Hello World
```sparql
PREFIX : <http://ontomind.org/supply-chain#>
SELECT * WHERE { ?s ?p ?o } LIMIT 10
```

### 测试 2：供应商概况
```sparql
PREFIX : <http://ontomind.org/supply-chain#>
SELECT ?name ?rating WHERE { ?s a :Supplier ; :name ?name ; :creditRating ?rating . }
```

### 测试 3：库存健康度
```sparql
PREFIX : <http://ontomind.org/supply-chain#>
SELECT ?product ?stock ?safe WHERE {
  ?inv a :Inventory ; :holdsProduct ?p ; :stockQuantity ?stock ; :safetyStock ?safe .
  ?p :productName ?product .
} ORDER BY (?stock - ?safe)
```

### 测试 4：今天的生产计划
```sparql
PREFIX : <http://ontomind.org/supply-chain#>
SELECT ?product ?qty ?start ?end WHERE {
  ?pp a :ProductionPlan ; :plannedQuantity ?qty ; :plannedStartDate ?start ; :plannedEndDate ?end ; :scheduledFor ?fg .
  ?fg :productName ?product .
}
```
