# ########################################
# # Networking: VPC & it's Components
# ########################################

#VPC
resource "aws_vpc" "main" {
  cidr_block           = var.vpc_cidr
  enable_dns_support   = true
  enable_dns_hostnames = true

  tags = {
    Name = "${var.project_name}-vpc"
  }
}

#IGW
resource "aws_internet_gateway" "igw" {
  vpc_id = aws_vpc.main.id

  tags = {
    Name = "${var.project_name}-igw"
  }
}

#ElasticIP for the NAT Gateway
resource "aws_eip" "nat_eip_az1" {
}

#NAT Gateway- one for all three AZs, to save money. If AZ1 fails, the nodes in the
#other AZs lose internet access too, so give each AZ its own in production.
resource "aws_nat_gateway" "nat_1a" {
  allocation_id = aws_eip.nat_eip_az1.id
  subnet_id     = aws_subnet.public[0].id

  tags = {
    Name = "${var.project_name}-nat-gw-1a"
  }
}

#Public Subnet
resource "aws_subnet" "public" {
  count                   = length(var.public_subnet_cidrs)
  vpc_id                  = aws_vpc.main.id
  cidr_block              = var.public_subnet_cidrs[count.index]
  availability_zone       = var.availability_zone[count.index]
  map_public_ip_on_launch = true

  tags = {
    Name                                            = "${var.project_name}-public-subnet-${count.index + 1}"
    "kubernetes.io/cluster/${var.eks_cluster_name}" = "shared"
    "kubernetes.io/role/elb"                        = "1"
  }
}

#Private Subnet
resource "aws_subnet" "private" {
  count             = length(var.private_subnet_cidrs)
  vpc_id            = aws_vpc.main.id
  cidr_block        = var.private_subnet_cidrs[count.index]
  availability_zone = var.availability_zone[count.index]

  tags = {
    Name                                            = "${var.project_name}-private-subnet-${count.index + 1}"
    "kubernetes.io/cluster/${var.eks_cluster_name}" = "shared"
    "kubernetes.io/role/internal-elb"               = "1"
  }
}

#Route Table for Public Subnets
resource "aws_route_table" "public" {
  vpc_id = aws_vpc.main.id

  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.igw.id
  }

  tags = {
    Name = "${var.project_name}-public-rt"
  }
}

#Route Table Association for Public Subnets
resource "aws_route_table_association" "public" {
  count          = length(aws_subnet.public)
  subnet_id      = aws_subnet.public[count.index].id
  route_table_id = aws_route_table.public.id
}

#Route Table for Private Subnet AZ1
resource "aws_route_table" "rt_private_1a" {
  vpc_id = aws_vpc.main.id

  route {
    cidr_block     = "0.0.0.0/0"
    nat_gateway_id = aws_nat_gateway.nat_1a.id
  }

  tags = {
    Name = "${var.project_name}-private-rt-1a"
  }
}

#Route Table for Private Subnet AZ2
resource "aws_route_table" "rt_private_1b" {
  vpc_id = aws_vpc.main.id

  route {
    cidr_block     = "0.0.0.0/0"
    nat_gateway_id = aws_nat_gateway.nat_1a.id
  }

  tags = {
    Name = "${var.project_name}-private-rt-1b"
  }
}

#Route Table for Private Subnet AZ3
resource "aws_route_table" "rt_private_1c" {
  vpc_id = aws_vpc.main.id

  route {
    cidr_block     = "0.0.0.0/0"
    nat_gateway_id = aws_nat_gateway.nat_1a.id
  }

  tags = {
    Name = "${var.project_name}-private-rt-1c"
  }
}

#Route Table Association for Private Subnet AZ1
resource "aws_route_table_association" "private_1a" {
  subnet_id      = aws_subnet.private[0].id
  route_table_id = aws_route_table.rt_private_1a.id
}

#Route Table Association for Private Subnet AZ2
resource "aws_route_table_association" "private_1b" {
  subnet_id      = aws_subnet.private[1].id
  route_table_id = aws_route_table.rt_private_1b.id
}

#Route Table Association for Private Subnet AZ3
resource "aws_route_table_association" "private_1c" {
  subnet_id      = aws_subnet.private[2].id
  route_table_id = aws_route_table.rt_private_1c.id
}
